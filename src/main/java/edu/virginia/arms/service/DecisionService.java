package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.exception.ConflictException;
import edu.virginia.arms.exception.InvalidDecisionException;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.security.DecisionActor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The single path by which a certifier's decision is recorded. The web form, bulk page and
 * REST API all come through here, so authorization, validation, idempotency and
 * notify-first (§5) apply the same way to each.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DecisionService {

    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final CertifierIdentityService certifierIdentity;
    private final AuditService auditService;
    private final ConnectorService connectorService;

    /**
     * Record a decision, notifying the Source System first. If the source does not confirm,
     * this throws and nothing is stored, leaving the item pending for a retry.
     */
    @Transactional
    public Decision recordDecision(UUID scopeItemId, DecisionRequest request, DecisionActor actor) {
        ScopeItem item = scopeItemRepository.findByIdAndDeletedAtIsNull(scopeItemId)
                .orElseThrow(() -> new ResourceNotFoundException("ScopeItem", scopeItemId.toString()));

        String certifierId = certifierIdentity.identifierFor(actor.username());
        boolean assigned = certifierId.equals(item.getAssignedCertifierId());
        if (!assigned && !actor.admin()) {
            throw new AccessDeniedException("This item is not assigned to you.");
        }

        String value = request.getDecision();
        String key = request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank()
                ? request.getIdempotencyKey()
                : decisionId(item, certifierId, value);

        Optional<Decision> replay = decisionRepository.findByIdempotencyKey(key);
        if (replay.isPresent()) {
            Decision existing = replay.get();
            if (existing.getScopeItemId().equals(item.getId()) && existing.getDecision().equals(value)) {
                return existing;
            }
            throw new ConflictException("Idempotency key was already used for a different decision.");
        }

        if (item.isDecided()) {
            throw new ConflictException("A decision has already been recorded for this item.");
        }
        List<String> options = item.getDecisionOptions();
        if (options == null || !options.contains(value)) {
            // The AE MUST NOT submit a value the source did not declare (§3.3.1).
            throw new InvalidDecisionException("'" + value + "' is not an option for this item.");
        }
        CampaignRun run = campaignRunRepository
                .findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(
                        item.getCampaign().getId(), "active")
                .orElseThrow(() -> new ConflictException("This item's campaign has no active run."));

        Decision decision = Decision.builder()
                .scopeItemId(item.getId())
                .decision(value)
                .certifierId(certifierId)
                .delegatedFrom(assigned ? null : item.getAssignedCertifierId())
                .decidedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .channel(request.getChannel() != null ? request.getChannel() : "web")
                .comment(request.getComment())
                .campaignId(item.getCampaign().getId())
                .campaignRunId(run.getId())
                .idempotencyKey(key)
                .build();

        connectorService.dispatchDecision(item, decision);

        decision = decisionRepository.save(decision);
        item.recordDecision(decision);
        scopeItemRepository.save(item);
        campaignRunRepository.refreshDecidedCount(run.getId());
        audit(item, decision, actor);

        log.info("Recorded decision '{}' on scope item {} by {}", value, item.getId(), actor.username());
        return decision;
    }

    /**
     * The Decision id (§5.4). It has to satisfy two rules at once:
     * <ul>
     *   <li>a retry after a lost response reuses the id, so the source sees a replay;</li>
     *   <li>the same answer in a later cycle gets a new id, or the recertification would be
     *       taken for a replay of the last one and never recorded.</li>
     * </ul>
     * The number of decisions already stored does both: it does not change when an attempt
     * fails, and it grows when one succeeds.
     */
    private String decisionId(ScopeItem item, String certifierId, String value) {
        long recorded = decisionRepository.countByScopeItemId(item.getId());
        String seed = String.join("|", item.getId().toString(), Long.toString(recorded), certifierId,
                String.valueOf(value));
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private void audit(ScopeItem item, Decision decision, DecisionActor actor) {
        // HashMap, because comment and delegatedFrom are often null and Map.of rejects nulls.
        Map<String, Object> data = new HashMap<>();
        data.put("decision", decision.getDecision());
        data.put("certifierId", decision.getCertifierId());
        data.put("channel", decision.getChannel());
        data.put("campaignRunId", decision.getCampaignRunId().toString());
        if (decision.getComment() != null) data.put("comment", decision.getComment());
        if (decision.getDelegatedFrom() != null) data.put("delegatedFrom", decision.getDelegatedFrom());
        auditService.logDecision("ScopeItem", item.getId(), actor.username(), actor.username(),
                decision.getComment(), data);
    }

    @Transactional(readOnly = true)
    public List<Decision> getDecisionsForScopeItem(UUID scopeItemId) {
        return decisionRepository.findByScopeItemId(scopeItemId);
    }

    @Transactional(readOnly = true)
    public Decision getDecision(UUID id) {
        return decisionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Decision", id.toString()));
    }
}
