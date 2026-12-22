package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.security.DecisionActor;
import edu.virginia.arms.service.mail.CampaignMailer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What ARMS does to runs without being asked: opens them on their start date, sends the
 * launch notice and reminders, records the default decision for items nobody decided, and
 * closes them after their end date.
 *
 * <p>{@link #runOnce} is one pass over all runs. It is safe to repeat: each step first
 * checks what is still owed, so a pass that fails halfway is finished by the next one.
 * It is deliberately not transactional. Each run is handled in its own transactions, so
 * one bad run cannot roll back the work done for the others.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RunLifecycleService {

    /** Recorded as the certifier of a default decision, and as the actor in the audit log. */
    public static final String SYSTEM_ACTOR = "arms-system";
    public static final String DEFAULT_CHANNEL = "default_action";

    private final CampaignRunRepository runRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final CampaignService campaignService;
    private final ConnectorService connectorService;
    private final DecisionService decisionService;
    private final CampaignMailer mailer;

    /** Time zone in which a run's start and end dates are read. Blank: the server's. */
    @Value("${arms.scheduler.zone:}")
    private String zone;

    /**
     * How long after its end date a run is kept open to retry default decisions the source
     * system did not accept. After that it closes and the failures go in the summary.
     */
    @Value("${arms.scheduler.close-retry-hours:24}")
    private long closeRetryHours;

    /** How long to wait before resending mail that the mail server did not take at all. */
    @Value("${arms.scheduler.mail-retry-minutes:60}")
    private long mailRetryMinutes;

    /** Runs whose mail could not be delivered, and when to try again. Lost on restart, which only means an earlier retry. */
    private final Map<UUID, Instant> mailRetryAt = new ConcurrentHashMap<>();

    /** Last problem logged per run, so a run that is stuck is reported once, not every pass. */
    private final Map<UUID, String> reported = new ConcurrentHashMap<>();

    public void runOnce(Clock clock) {
        ZoneId zoneId = zone == null || zone.isBlank() ? ZoneId.systemDefault() : ZoneId.of(zone.trim());
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, zoneId);

        for (CampaignRun run : runRepository.findDueToOpen(today)) {
            guarded(run.getId(), "open", () -> open(run, today));
        }
        for (CampaignRun run : runRepository.findAllActive()) {
            guarded(run.getId(), "send mail for", () -> sendDueMail(run, now));
        }
        for (CampaignRun run : runRepository.findDueToClose(today)) {
            guarded(run.getId(), "close", () -> close(run, now, zoneId));
        }
    }

    private void open(CampaignRun run, LocalDate today) {
        if (run.getEndDate() != null && run.getEndDate().isBefore(today)) {
            throw new IllegalStateException("its end date has already passed; change the dates or open it by hand");
        }
        UUID campaignId = run.getCampaign().getId();
        // Ask the source what is in scope now: the run should start from current facts,
        // not from whatever was read when the run was drafted.
        if (campaignService.hasSource(campaignId)) {
            connectorService.syncCampaign(campaignId);
        }
        campaignService.activateRun(run.getId());
        log.info("Scheduler opened run {}", run.getId());
    }

    private void sendDueMail(CampaignRun run, Instant now) {
        Instant retryAt = mailRetryAt.get(run.getId());
        if (retryAt != null && now.isBefore(retryAt)) {
            return;
        }
        if (run.getLaunchNotifiedAt() == null) {
            afterMail(run, now, mailer.sendLaunch(run.getId(), now));
            return;
        }
        int interval = run.getReminderIntervalDays() != null ? run.getReminderIntervalDays() : 0;
        int max = run.getMaxReminders() != null ? run.getMaxReminders() : 0;
        int sent = run.getRemindersSent() != null ? run.getRemindersSent() : 0;
        if (interval <= 0 || sent >= max) {
            return;
        }
        Instant last = run.getLastReminderAt() != null ? run.getLastReminderAt() : run.getLaunchNotifiedAt();
        if (!now.isBefore(last.plus(Duration.ofDays(interval)))) {
            afterMail(run, now, mailer.sendReminder(run.getId(), now));
        }
    }

    /** When the mail server took nothing, wait before trying the same mail again. */
    private void afterMail(CampaignRun run, Instant now, CampaignMailer.Outcome outcome) {
        if (outcome != null && outcome.nothingDelivered()) {
            mailRetryAt.put(run.getId(), now.plus(Duration.ofMinutes(mailRetryMinutes)));
            throw new IllegalStateException("none of its " + outcome.failed() + " message(s) could be delivered; "
                    + "trying again in " + mailRetryMinutes + " minutes. Check the campaign's email connector");
        }
        mailRetryAt.remove(run.getId());
    }

    private void close(CampaignRun run, Instant now, ZoneId zoneId) {
        UUID campaignId = run.getCampaign().getId();
        int total = run.getTotalItems() != null ? run.getTotalItems() : 0;

        int defaulted = 0, failed = 0;
        String value = run.getDefaultDecisionValue();
        List<ScopeItem> pending = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending");
        if (value != null && !value.isBlank()) {
            for (ScopeItem item : pending) {
                // Only where the source system offers this answer for this item (§3.3.1).
                if (item.getDecisionOptions() == null || !item.getDecisionOptions().contains(value)) {
                    continue;
                }
                try {
                    DecisionRequest request = new DecisionRequest();
                    request.setDecision(value);
                    request.setChannel(DEFAULT_CHANNEL);
                    request.setComment("No decision by the end of the run. Recorded as the run's default.");
                    decisionService.recordDecision(item.getId(), request, new DecisionActor(SYSTEM_ACTOR, true));
                    defaulted++;
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Default decision for item {} in run {} was not recorded: {}",
                            item.getId(), run.getId(), e.getMessage());
                }
            }
        }

        Instant giveUp = run.getEndDate().plusDays(1).atStartOfDay(zoneId).toInstant()
                .plus(Duration.ofHours(closeRetryHours));
        if (failed > 0 && now.isBefore(giveUp)) {
            // Usually the source system is unreachable. Keep the run open and try again.
            throw new IllegalStateException(failed + " default decision(s) were not accepted by the source "
                    + "system; the run stays open and will be retried until " + giveUp);
        }

        CampaignRun closed = campaignService.closeRun(run.getId());
        int decided = closed.getDecidedItems() != null ? closed.getDecidedItems() : 0;
        int undecided = (int) scopeItemRepository.countPendingByCampaignId(campaignId);
        log.info("Scheduler closed run {}: {} of {} decided ({} by default), {} undecided, {} defaults failed",
                run.getId(), decided, total, defaulted, undecided, failed);
        try {
            mailer.sendClosed(run.getId(), new CampaignMailer.CloseSummary(
                    total, Math.max(decided - defaulted, 0), defaulted, undecided, failed));
        } catch (RuntimeException e) {
            // The run is closed and stays closed; only the summary is missing.
            log.error("Run {} closed, but its summary could not be sent to the campaign managers", run.getId(), e);
        }
    }

    private void guarded(UUID runId, String what, Runnable step) {
        try {
            step.run();
            reported.remove(runId);
        } catch (RuntimeException e) {
            String problem = what + ": " + e.getMessage();
            if (!Objects.equals(reported.put(runId, problem), problem)) {
                log.warn("Scheduler could not {} run {}: {}", what, runId, e.getMessage());
            }
        }
    }
}
