package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.*;
import edu.virginia.arms.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service for recording and managing decisions on ScopeItems.
 * Handles decision validation, idempotency, remediation dispatch, and audit logging.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DecisionService {

    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;
    private final CommunicationLogRepository communicationLogRepository;
    private final RemediationDispatchRepository remediationDispatchRepository;
    private final AuditService auditService;

    /**
     * Records a decision on a ScopeItem.
     * Handles idempotency (SARM §11.5) and triggers remediation if needed.
     */
    @Transactional
    public Decision recordDecision(UUID scopeItemId, DecisionRequest request) {
        ScopeItem scopeItem = scopeItemRepository.findByIdAndDeletedAtIsNull(scopeItemId)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException(
                        "ScopeItem", scopeItemId.toString()));

        if (scopeItem.isDecided()) {
            throw new edu.virginia.arms.exception.ConflictException(
                    "ScopeItem " + scopeItemId + " already has a decision recorded");
        }

        // Idempotency: check for duplicate decision
        if (request.getIdempotencyKey() != null) {
            return decisionRepository.findByIdempotencyKey(request.getIdempotencyKey())
                    .orElseGet(() -> createNewDecision(scopeItem, request));
        }

        return createNewDecision(scopeItem, request);
    }

    private Decision createNewDecision(ScopeItem scopeItem, DecisionRequest request) {
        Decision decision = Decision.builder()
                .scopeItemId(scopeItem.getId())
                .decision(request.getDecision())
                .certifierId(request.getCertifierId())
                .decidedAt(Instant.now())
                .channel(request.getChannel())
                .comment(request.getComment())
                .campaignId(request.getCampaignId() != null ? UUID.fromString(request.getCampaignId()) : null)
                .delegatedFrom(request.getDelegatedFrom())
                .idempotencyKey(request.getIdempotencyKey() != null ? request.getIdempotencyKey() : UUID.randomUUID().toString())
                .build();

        decision = decisionRepository.save(decision);

        // Update scope item
        scopeItem.recordDecision(decision);
        scopeItemRepository.save(scopeItem);

        // Update run counters
        CampaignRun run = scopeItem.getCampaignRun();
        run.setDecidedItems(run.getDecidedItems() + 1);
        if (run.getDecidedItems() >= run.getTotalItems() && run.isActive()) {
            run.close();
            log.info("All items decided for run {}, auto-closing", run.getId());
        }
        campaignRunRepository.save(run);

        // Log the decision for audit
        Map<String, Object> decisionData = Map.of(
                "decision", decision.getDecision(),
                "certifierId", decision.getCertifierId(),
                "channel", decision.getChannel(),
                "comment", decision.getComment()
        );
        auditService.logDecision("ScopeItem", scopeItem.getId(),
                request.getCertifierId(), request.getCertifierId(),
                request.getComment(), decisionData);

        // Dispatch remediation if decision is revoke/remove
        if (isRemediableDecision(request.getDecision())) {
            dispatchRemediation(scopeItem, decision);
        }

        log.info("Recorded decision '{}' for ScopeItem {} by certifier {}",
                request.getDecision(), scopeItem.getId(), request.getCertifierId());

        return decision;
    }

    @Transactional(readOnly = true)
    public List<Decision> getDecisionsForScopeItem(UUID scopeItemId) {
        return decisionRepository.findByScopeItemId(scopeItemId);
    }

    @Transactional(readOnly = true)
    public Decision getDecision(UUID id) {
        return decisionRepository.findById(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Decision", id.toString()));
    }

    private boolean isRemediableDecision(String decision) {
        return "revoke".equals(decision) || "remove".equals(decision);
    }

    private void dispatchRemediation(ScopeItem scopeItem, Decision decision) {
        try {
            CampaignRun run = scopeItem.getCampaignRun();
            Campaign campaign = run.getCampaign();

            // Remediation target is now obtained from campaign contextData
            // (previously came from the SARM source connector's base URL)
            String target = (String) campaign.getContextData().get("remediation_target");
            if (target == null || target.isBlank()) {
                log.warn("No remediation target configured for campaign {}, skipping remediation dispatch", campaign.getId());
                return;
            }

            RemediationDispatch dispatch = RemediationDispatch.builder()
                    .scopeItemId(scopeItem.getId())
                    .campaignRunId(run.getId())
                    .triggeringDecision(decision.getDecision())
                    .target(target)
                    .action(decision.getDecision())
                    .status("pending")
                    .build();

            dispatch = remediationDispatchRepository.save(dispatch);
            dispatch.dispatch();
            remediationDispatchRepository.save(dispatch);

            log.info("Dispatched remediation {} for ScopeItem {}",
                    decision.getDecision(), scopeItem.getId());
        } catch (Exception e) {
            log.error("Failed to dispatch remediation for ScopeItem {}: {}",
                    scopeItem.getId(), e.getMessage());
            // Don't fail the decision — remediation is best-effort
        }
    }

    // Required references injected by Spring via setter
    private CampaignRunRepository campaignRunRepository;

    @Autowired
    public void setCampaignRunRepository(CampaignRunRepository campaignRunRepository) {
        this.campaignRunRepository = campaignRunRepository;
    }
}
