package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.SarmEvent;
import edu.virginia.arms.entity.RemediationDispatch;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.SarmEventLog;
import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.repository.SarmEventLogRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Receives and processes inbound SARM events (§7). Events are unidirectional
 * (SS → AE), delivered at-least-once; the event {@code id} is the idempotency
 * key (§7.3).
 *
 * <p>SARM defines no event vocabulary (§7.2): the {@code type} is opaque and
 * a consumer MUST ignore types it does not recognize. This service recognizes
 * the two <em>conventional</em> (illustrative) types the ARMS AE cares about:</p>
 * <ul>
 *   <li>{@code remediation.confirmed} — the async completion signal for a
 *       Decision that returned 202 (§5.4); confirms the {@link RemediationDispatch}.</li>
 *   <li>{@code scope.discovered} — the LEVEL 3 push signal that new/changed
 *       ScopeItems exist (§4.6); recorded so an operator/scheduler can re-sync.</li>
 * </ul>
 * All other types are accepted and recorded, then ignored.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SarmEventService {

    private final SarmEventLogRepository eventLogRepository;
    private final RemediationDispatchRepository remediationDispatchRepository;
    private final ScopeItemRepository scopeItemRepository;

    /** Outcome of receiving an event, used by the controller to choose a status. */
    public enum Result {
        /** New event, processed (or accepted-and-ignored for unknown types). */
        ACCEPTED,
        /** Event id already seen; ignored per idempotency (§7.3). */
        DUPLICATE
    }

    /**
     * Receive one inbound event. Idempotent on the event {@code id} (§7.3):
     * a redelivered event is recognized and NOT reprocessed.
     */
    @Transactional
    public Result receive(SarmEvent event) {
        String eventId = event.getId();
        if (eventId == null || eventId.isBlank()) {
            // No idempotency key — still accept (at-least-once), but we cannot dedup.
            log.warn("SARM event received with no id (type={}, source={}); processing without dedup",
                    event.getType(), event.getSource());
        } else if (eventLogRepository.existsByEventId(eventId)) {
            log.info("SARM event {} already processed; ignoring duplicate (§7.3)", eventId);
            return Result.DUPLICATE;
        }

        SarmEventLog logEntry = SarmEventLog.builder()
                .eventId(eventId)
                .eventType(event.getType())
                .source(event.getSource())
                .occurredAt(event.getOccurredAt())
                .payload(toPayloadMap(event))
                .outcome("processed")
                .build();

        try {
            dispatch(event, logEntry);
        } catch (Exception e) {
            // Never fail the webhook on a processing error — record it and ack.
            logEntry.setOutcome("error");
            logEntry.setNote(truncate(e.getMessage()));
            log.error("Error processing SARM event {} (type={}): {}", eventId, event.getType(), e.getMessage(), e);
        }

        try {
            eventLogRepository.save(logEntry);
        } catch (DataIntegrityViolationException dup) {
            // Race: the same event id was persisted concurrently. Treat as duplicate.
            log.info("SARM event {} raced with a concurrent delivery; treating as duplicate", eventId);
            return Result.DUPLICATE;
        }
        return Result.ACCEPTED;
    }

    /** Route the event to a handler by its (conventional) type; unknown types are ignored (§7.2). */
    private void dispatch(SarmEvent event, SarmEventLog logEntry) {
        String type = event.getType();
        if (type == null) {
            logEntry.setOutcome("ignored");
            logEntry.setNote("event has no type");
            return;
        }
        switch (type) {
            case SarmEvent.TYPE_REMEDIATION_CONFIRMED -> handleRemediationConfirmed(event, logEntry);
            case SarmEvent.TYPE_SCOPE_DISCOVERED -> handleScopeDiscovered(event, logEntry);
            default -> {
                // §7.2: a consumer MUST ignore event types it does not recognize.
                logEntry.setOutcome("ignored");
                logEntry.setNote("unrecognized event type: " + type);
                log.info("Ignoring unrecognized SARM event type '{}' (id={})", type, event.getId());
            }
        }
    }

    /**
     * Async Decision completion (§5.4): a SS that returned 202 reports it has
     * finished acting. Correlated to the original Decision by {@code scopeItemId}
     * (the opaque SOURCE id) — resolve to the local item and confirm the most
     * recent still-open {@link RemediationDispatch}.
     */
    private void handleRemediationConfirmed(SarmEvent event, SarmEventLog logEntry) {
        Map<String, Object> data = event.getData();
        String sourceScopeId = data != null ? asString(data.get("scopeItemId")) : null;
        if (sourceScopeId == null || sourceScopeId.isBlank()) {
            logEntry.setOutcome("ignored");
            logEntry.setNote("remediation.confirmed missing data.scopeItemId; cannot correlate");
            return;
        }

        Optional<ScopeItem> itemOpt = scopeItemRepository.findBySourceId(sourceScopeId);
        if (itemOpt.isEmpty()) {
            logEntry.setOutcome("ignored");
            logEntry.setNote("no local scope item for source id " + sourceScopeId);
            return;
        }
        ScopeItem item = itemOpt.get();

        // Find the most recent dispatch that is awaiting confirmation for this item.
        List<RemediationDispatch> dispatches = remediationDispatchRepository
                .findByScopeItemId(item.getId(), PageRequest.of(0, 20))
                .getContent();

        RemediationDispatch target = dispatches.stream()
                .filter(d -> "dispatched".equals(d.getStatus()) || "pending".equals(d.getStatus()))
                .findFirst()
                .orElse(null);

        if (target == null) {
            logEntry.setOutcome("ignored");
            logEntry.setNote("no open dispatch awaiting confirmation for source id " + sourceScopeId);
            return;
        }

        Map<String, Object> response = new HashMap<>();
        response.put("event", "remediation.confirmed");
        response.put("eventId", event.getId());
        if (event.getSource() != null) response.put("source", event.getSource());
        Object status = data.get("status");
        if (status != null) response.put("status", status);

        target.confirm(response);
        remediationDispatchRepository.save(target);

        logEntry.setNote("confirmed dispatch " + target.getId() + " for scope item " + item.getId());
        log.info("remediation.confirmed: dispatch {} (item {}) marked confirmed via event {}",
                target.getId(), item.getId(), event.getId());
    }

    /**
     * LEVEL 3 push (§4.6): the SS reports new/changed ScopeItems exist. ARMS
     * records the signal; actual re-discovery is an AE-internal action (an
     * operator or scheduler triggers {@code ConnectorService.discoverScopeItems}).
     */
    private void handleScopeDiscovered(SarmEvent event, SarmEventLog logEntry) {
        String source = event.getSource();
        logEntry.setNote("scope.discovered signal from " + source + "; re-sync required");
        log.info("scope.discovered from {} (event {}): re-sync recommended for its campaigns",
                source, event.getId());
    }

    private Map<String, Object> toPayloadMap(SarmEvent event) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", event.getId());
        m.put("type", event.getType());
        m.put("occurredAt", event.getOccurredAt());
        m.put("source", event.getSource());
        m.put("data", event.getData());
        return m;
    }

    private static String asString(Object o) {
        return o == null ? null : o.toString();
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 1900 ? s.substring(0, 1900) : s;
    }
}
