package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.SarmEvent;
import edu.virginia.arms.entity.RemediationDispatch;
import edu.virginia.arms.entity.SarmEventLog;
import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.repository.SarmEventLogRepository;
import edu.virginia.arms.security.SarmPeer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Receives inbound SARM events (§7) on the return channel. Delivery is at-least-once and the
 * event {@code id} is the idempotency key, scoped to the Source System that sent it.
 *
 * <p>ARMS acts on one conventional type, {@code remediation.confirmed}: the completion signal
 * for a Decision answered with 202 (§5.4). {@code scope.discovered} is recorded for an
 * operator to act on. Anything else is recorded and ignored (§7.2).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SarmEventService {

    static final String PROCESSED = "processed";
    static final String IGNORED = "ignored";
    /** A completion with no matching open dispatch yet; see {@link #reconcileUnmatched()}. */
    static final String UNMATCHED = "unmatched";
    private static final int RECONCILE_BATCH = 100;

    private final SarmEventLogRepository eventLogRepository;
    private final RemediationDispatchRepository remediationDispatchRepository;

    public enum Result { ACCEPTED, DUPLICATE }

    /**
     * Record and process one event. Processing errors propagate: the sender then gets a 5xx
     * and redelivers, which is safer than acknowledging a completion ARMS failed to apply.
     */
    @Transactional
    public Result receive(SarmEvent event, SarmPeer peer) {
        if (eventLogRepository.existsByConnectorIdAndEventId(peer.connectorId(), event.getId())) {
            return Result.DUPLICATE;
        }
        // Flush now so that a concurrent delivery of the same id fails here, before any effect.
        SarmEventLog entry = eventLogRepository.saveAndFlush(SarmEventLog.builder()
                .connectorId(peer.connectorId())
                .eventId(event.getId())
                .eventType(event.getType())
                .source(event.getSource())
                .occurredAt(event.getOccurredAt())
                .payload(toPayload(event))
                .outcome(PROCESSED)
                .build());

        if (SarmEvent.TYPE_REMEDIATION_CONFIRMED.equals(event.getType())) {
            confirmRemediation(entry);
        } else if (SarmEvent.TYPE_SCOPE_DISCOVERED.equals(event.getType())) {
            entry.setNote("Scope changed at " + peer.connectorName() + "; re-read scope for its campaigns.");
        } else {
            entry.setOutcome(IGNORED);
            entry.setNote("Unrecognized event type (§7.2)");
        }
        log.info("SARM event {} ({}) from {}: {}", event.getId(), event.getType(),
                peer.connectorName(), entry.getOutcome());
        return Result.ACCEPTED;
    }

    /** Whether this source's event id has already been recorded (§7.3). */
    @Transactional(readOnly = true)
    public boolean isRecorded(SarmEvent event, SarmPeer peer) {
        return eventLogRepository.existsByConnectorIdAndEventId(peer.connectorId(), event.getId());
    }

    /**
     * A fast source can confirm between its 202 and the commit of the ARMS transaction that
     * sent the decision, when there is no dispatch to match yet. Retry those for a day.
     */
    @Scheduled(fixedDelayString = "${arms.events.reconcile-interval-ms:30000}")
    @net.javacrumbs.shedlock.spring.annotation.SchedulerLock(name = "arms-event-reconcile", lockAtMostFor = "PT5M")
    @Transactional
    public void reconcileUnmatched() {
        // Every eligible event, not only the oldest: events that can never match (say, for a
        // decision whose transaction rolled back after a 202) must not crowd out newer ones.
        List<UUID> ids = eventLogRepository.findIdsByOutcomeReceivedAfter(
                UNMATCHED, Instant.now().minus(Duration.ofDays(1)));
        for (int from = 0; from < ids.size(); from += RECONCILE_BATCH) {
            eventLogRepository.findAllById(ids.subList(from, Math.min(from + RECONCILE_BATCH, ids.size())))
                    .forEach(this::confirmRemediation);
        }
    }

    private void confirmRemediation(SarmEventLog entry) {
        Object data = entry.getPayload().get("data");
        Map<?, ?> fields = data instanceof Map<?, ?> map ? map : Map.of();
        String decisionId = text(fields.get("decisionId"));
        String scopeItemId = text(fields.get("scopeItemId"));
        if (decisionId == null && scopeItemId == null) {
            entry.setOutcome(IGNORED);
            entry.setNote("Neither data.decisionId nor data.scopeItemId is present; cannot correlate.");
            return;
        }

        UUID connectorId = entry.getConnectorId();
        // Prefer the Decision id: an item can have been decided more than once.
        List<RemediationDispatch> open = decisionId != null
                ? remediationDispatchRepository.findOpenByDecision(connectorId, decisionId)
                : remediationDispatchRepository.findOpenByScopeItem(connectorId, scopeItemId);
        if (open.isEmpty() && decisionId != null && scopeItemId != null) {
            // A dispatch from before V13 that the backfill could not give a Decision id.
            // Only those: falling back to any open dispatch on the item could confirm one
            // from another cycle while the matching one is still being committed.
            open = remediationDispatchRepository.findOpenLegacyByScopeItem(connectorId, scopeItemId);
        }
        if (open.isEmpty()) {
            entry.setOutcome(UNMATCHED);
            entry.setNote("No decision is awaiting confirmation for this event yet.");
            return;
        }

        RemediationDispatch dispatch = open.get(0);
        Map<String, Object> response = new HashMap<>();
        if (dispatch.getResponseData() != null) {
            response.putAll(dispatch.getResponseData());
        }
        response.put("event", SarmEvent.TYPE_REMEDIATION_CONFIRMED);
        response.put("eventId", entry.getEventId());
        dispatch.confirm(response);
        remediationDispatchRepository.save(dispatch);
        entry.setOutcome(PROCESSED);
        entry.setNote("Confirmed dispatch " + dispatch.getId());
    }

    private static Map<String, Object> toPayload(SarmEvent event) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("id", event.getId());
        payload.put("type", event.getType());
        payload.put("occurredAt", event.getOccurredAt());
        payload.put("source", event.getSource());
        payload.put("data", event.getData());
        return payload;
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }
}
