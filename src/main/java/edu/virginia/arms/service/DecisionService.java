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
    private final ConnectorService connectorService;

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

        // Notify the source system FIRST (SARM §5) and confirm the submission before
        // recording anything locally. In v0.3 remediation is NOT a SARM call — the
        // source system acts on the decision internally and MAY confirm asynchronously
        // via a remediation.confirmed event (a 202 counts as a confirmed submission).
        // If the source rejects the decision (409/400/other) or is unreachable, this
        // throws and the transaction rolls back so nothing is recorded — the error
        // surfaces to the certifier, who can retry the send.
        connectorService.dispatchDecision(scopeItem, decision);

        decision = decisionRepository.save(decision);

        // Update scope item
        scopeItem.recordDecision(decision);
        scopeItemRepository.save(scopeItem);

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

}
