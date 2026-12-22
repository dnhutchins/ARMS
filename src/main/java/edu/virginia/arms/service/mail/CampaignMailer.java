package edu.virginia.arms.service.mail;

import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.CommunicationLog;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.EmailConnector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.User;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.CommunicationLogRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.repository.UserRepository;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Campaign email. Certifiers get one message per run, however many items they have: a
 * notice when the run opens and reminders while they still have items. Campaign managers
 * get a summary when the run closes.
 *
 * <p>Every message, sent or not, is written to the communication log, including the ones
 * that could not be addressed. Mail goes out through the campaign's email connector; a
 * campaign without one sends nothing.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignMailer {

    public static final String LAUNCH = "launch";
    public static final String REMINDER = "reminder";
    public static final String CLOSED = "closed";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);

    private final CampaignRunRepository runRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final UserRepository userRepository;
    private final CommunicationLogRepository logRepository;
    private final MailSenderFactory senderFactory;
    private final ITemplateEngine templateEngine;

    /** Links in mail are absolute, so they need the public address of this deployment. */
    @Value("${arms.base-url:}")
    private String baseUrl;

    /** What happened to the mail for one run: how many were sent, failed, or had no address. */
    public record Outcome(int sent, int failed, int skipped) {
        static final Outcome NONE = new Outcome(0, 0, 0);

        /** Nothing got through: the mail server is the problem, not one address. */
        public boolean nothingDelivered() {
            return sent == 0 && failed > 0;
        }
    }

    /** What closing a run did, for the managers' summary. */
    public record CloseSummary(int total, int decided, int defaulted, int stillUndecided, int defaultFailed) {}

    /**
     * Tell every certifier with pending items that the run is open, and record that it was
     * done. If no message at all could be delivered the run is left as it was, so the caller
     * can try again later; one bad address among good ones does not cause a resend.
     */
    @Transactional
    public Outcome sendLaunch(UUID runId, Instant now) {
        CampaignRun run = runRepository.findById(runId).orElseThrow();
        Outcome outcome = toCertifiers(run, LAUNCH, 0);
        if (!outcome.nothingDelivered()) {
            run.setLaunchNotifiedAt(now);
            runRepository.save(run);
        }
        return outcome;
    }

    /** Remind every certifier who still has pending items. Counts as one of the run's reminders. */
    @Transactional
    public Outcome sendReminder(UUID runId, Instant now) {
        CampaignRun run = runRepository.findById(runId).orElseThrow();
        int number = (run.getRemindersSent() != null ? run.getRemindersSent() : 0) + 1;
        Outcome outcome = toCertifiers(run, REMINDER, number);
        if (!outcome.nothingDelivered()) {
            run.setRemindersSent(number);
            run.setLastReminderAt(now);
            runRepository.save(run);
        }
        return outcome;
    }

    /** Send the campaign managers a summary of a run that has just closed. */
    @Transactional
    public Outcome sendClosed(UUID runId, CloseSummary summary) {
        CampaignRun run = runRepository.findById(runId).orElseThrow();
        EmailConnector connector = connector(run);
        if (connector == null) return Outcome.NONE;

        Campaign campaign = run.getCampaign();
        String subject = oneLine("Closed: " + campaign.getName());
        int sent = 0, failed = 0;
        for (User manager : userRepository.findCampaignManagersWithEmail()) {
            Map<String, Object> model = new HashMap<>();
            model.put("name", manager.getDisplayName());
            model.put("campaignName", campaign.getName());
            model.put("summary", summary);
            model.put("link", link("/campaigns/runs/" + run.getId()));
            String text = "The attestation run for \"" + campaign.getName() + "\" has closed.\n\n"
                    + "Items: " + summary.total() + "\n"
                    + "Decided by certifiers: " + summary.decided() + "\n"
                    + "Decided by the default at close: " + summary.defaulted() + "\n"
                    + "Left undecided: " + summary.stillUndecided() + "\n"
                    + (summary.defaultFailed() > 0
                        ? "Default decisions the source system did not accept: " + summary.defaultFailed() + "\n" : "")
                    + (model.get("link") != null ? "\nRun details: " + model.get("link") + "\n" : "");
            if (deliver(connector, run, CLOSED, manager.getEmail(), subject, text,
                    render("mail/run-closed", model), Map.of("total", summary.total()))) {
                sent++;
            } else {
                failed++;
            }
        }
        return new Outcome(sent, failed, 0);
    }

    private Outcome toCertifiers(CampaignRun run, String kind, int reminderNumber) {
        EmailConnector connector = connector(run);
        if (connector == null) return Outcome.NONE;

        Campaign campaign = run.getCampaign();
        // TreeMap: a fixed order, so a rerun after a failure addresses people the same way.
        Map<String, Long> pendingByCertifier = scopeItemRepository
                .findByCampaignIdAndStatus(campaign.getId(), "pending").stream()
                .filter(item -> item.getAssignedCertifierId() != null)
                .collect(Collectors.groupingBy(ScopeItem::getAssignedCertifierId, TreeMap::new, Collectors.counting()));

        int maxReminders = run.getMaxReminders() != null ? run.getMaxReminders() : 0;
        boolean last = REMINDER.equals(kind) && reminderNumber >= maxReminders;
        String dueDate = run.getEndDate() != null ? DATE.format(run.getEndDate()) : null;
        String subject = oneLine(switch (kind) {
            case REMINDER -> (last ? "Final reminder: " : "Reminder: ") + "access reviews waiting for you";
            default -> "Access reviews waiting for you";
        } + " (" + campaign.getName() + ")");

        int sent = 0, failed = 0, skipped = 0;
        for (Map.Entry<String, Long> entry : pendingByCertifier.entrySet()) {
            String identifier = entry.getKey();
            long count = entry.getValue();
            List<User> users = userRepository.findByCertifierIdentifier(identifier);
            User user = users.isEmpty() ? null : users.get(0);
            if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
                skip(run, kind, identifier, subject, user == null
                        ? "No ARMS user answers to this certifier identifier."
                        : "The ARMS user " + user.getUsername() + " has no email address.", count);
                skipped++;
                continue;
            }
            Map<String, Object> model = new HashMap<>();
            model.put("name", user.getDisplayName());
            model.put("campaignName", campaign.getName());
            model.put("count", count);
            model.put("dueDate", dueDate);
            model.put("reminder", REMINDER.equals(kind));
            model.put("last", last);
            model.put("link", link("/attest"));
            String text = (REMINDER.equals(kind) ? "This is a reminder. " : "")
                    + "You have " + count + (count == 1 ? " access review" : " access reviews")
                    + " waiting for your decision in \"" + campaign.getName() + "\".\n"
                    + (dueDate != null ? "Please decide by " + dueDate + ".\n" : "")
                    + (last ? "This is the last reminder you will get.\n" : "")
                    + (model.get("link") != null ? "\nReview them here: " + model.get("link") + "\n" : "\nSign in to ARMS to review them.\n");
            if (deliver(connector, run, kind, user.getEmail(), subject, text,
                    render("mail/certifier-notice", model), Map.of("certifierId", identifier, "items", count))) {
                sent++;
            } else {
                failed++;
            }
        }
        log.info("Run {} ({}): {} mail sent to certifiers: {} sent, {} failed, {} without an address",
                run.getId(), campaign.getName(), kind, sent, failed, skipped);
        return new Outcome(sent, failed, skipped);
    }

    /** The campaign's email connector, or null when the campaign sends no mail. */
    private EmailConnector connector(CampaignRun run) {
        EmailConnector connector = run.getCampaign().getEmailConnector();
        if (connector == null || connector.getDeletedAt() != null
                || !Boolean.TRUE.equals(connector.isActive()) || connector.getStatus() != Connector.Status.ACTIVE) {
            return null;
        }
        return connector;
    }

    private boolean deliver(EmailConnector connector, CampaignRun run, String kind, String to,
                            String subject, String text, String html, Map<String, Object> metadata) {
        CommunicationLog entry = entry(run, kind, to, subject, metadata);
        try {
            JavaMailSender sender = senderFactory.forConnector(connector);
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, html);
            if (connector.getFromName() != null && !connector.getFromName().isBlank()) {
                helper.setFrom(new InternetAddress(connector.getFromAddress(), connector.getFromName(), "UTF-8"));
            } else {
                helper.setFrom(connector.getFromAddress());
            }
            sender.send(message);
            entry.setStatus("sent");
            logRepository.save(entry);
            return true;
        } catch (Exception e) {
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            entry.markFailed(reason.length() > 2000 ? reason.substring(0, 2000) : reason);
            logRepository.save(entry);
            log.warn("Mail to {} about run {} was not sent: {}", to, run.getId(), reason);
            return false;
        }
    }

    private void skip(CampaignRun run, String kind, String certifierId, String subject, String reason, long items) {
        CommunicationLog entry = entry(run, kind, certifierId, subject, Map.of("certifierId", certifierId, "items", items));
        entry.setStatus("skipped");
        entry.setErrorMessage(reason);
        logRepository.save(entry);
    }

    private CommunicationLog entry(CampaignRun run, String kind, String recipient, String subject,
                                   Map<String, Object> metadata) {
        return CommunicationLog.builder()
                .campaignId(run.getCampaign().getId())
                .campaignRunId(run.getId())
                .type("email")
                .recipient(recipient)
                .subject(subject)
                .templateName(kind)
                .metadata(new HashMap<>(metadata))
                .sentAt(Instant.now())
                .build();
    }

    private String render(String template, Map<String, Object> model) {
        Context context = new Context(Locale.US);
        context.setVariables(model);
        return templateEngine.process(template, context);
    }

    private String link(String path) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return null; // a relative link in mail is useless; the text says "sign in to ARMS"
        }
        return baseUrl.replaceAll("/+$", "") + path;
    }

    /** A subject is one header line. A campaign name must not be able to add another. */
    private static String oneLine(String value) {
        String flat = value.replaceAll("[\\r\\n]+", " ").trim();
        return flat.length() > 200 ? flat.substring(0, 200) : flat;
    }
}
