package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.DefaultAction;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.EmailConnectorRepository;
import edu.virginia.arms.repository.SarmSourceConnectorRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.repository.CertifierSourceConnectorRepository;
import edu.virginia.arms.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service for managing Campaigns and CampaignRuns.
 * Handles campaign CRUD and run lifecycle. Scope item discovery is handled by ConnectorService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignService {

    private final CampaignRepository campaignRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;
    private final AuditService auditService;
    private final SarmSourceConnectorRepository sarmSourceConnectorRepository;
    private final EmailConnectorRepository emailConnectorRepository;
    private final CertifierSourceConnectorRepository certifierSourceConnectorRepository;
    private final ConnectorService connectorService;

    @Transactional
    public Campaign createCampaign(CampaignCreateRequest request) {
        Campaign campaign = Campaign.builder()
                .name(request.getName())
                .description(request.getDescription())
                .campaignType(request.getCampaignType())
                .contextData(request.getContextData())
                .active(true)
                .build();

        if (request.getSarmSourceConnectorId() != null) {
            campaign.setSarmSourceConnector(
                    sarmSourceConnectorRepository.findById(request.getSarmSourceConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("SARM Source Connector", request.getSarmSourceConnectorId().toString())));
        }

        if (request.getEmailConnectorId() != null) {
            campaign.setEmailConnector(
                    emailConnectorRepository.findById(request.getEmailConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("Email Connector", request.getEmailConnectorId().toString())));
        }

        if (request.getCertifierSourceConnectorId() != null) {
            campaign.setCertifierSourceConnector(
                    certifierSourceConnectorRepository.findById(request.getCertifierSourceConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("Certifier Source Connector", request.getCertifierSourceConnectorId().toString())));
        }

        campaign = campaignRepository.save(campaign);
        log.info("Created campaign: {}", campaign.getName());
        auditService.logCreate("Campaign", campaign.getId(), "system", "System", campaign.getContextData());
        return campaign;
    }

    @Transactional(readOnly = true)
    public Campaign getCampaign(UUID id) {
        return campaignRepository.findById(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Campaign", id.toString()));
    }

    @Transactional(readOnly = true)
    public Page<Campaign> listCampaigns(Pageable pageable) {
        return campaignRepository.findByActiveTrueAndDeletedAtIsNull(pageable);
    }

    @Transactional
    public Campaign updateCampaign(UUID id, CampaignUpdateRequest request) {
        Campaign campaign = getCampaign(id);
        campaign.setName(request.getName());
        campaign.setDescription(request.getDescription());
        if (request.getCampaignType() != null) {
            campaign.setCampaignType(request.getCampaignType());
        }
        if (request.getSarmSourceConnectorId() != null) {
            campaign.setSarmSourceConnector(
                    sarmSourceConnectorRepository.findById(request.getSarmSourceConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("SARM Source Connector", request.getSarmSourceConnectorId().toString())));
        } else {
            campaign.setSarmSourceConnector(null);
        }

        if (request.getEmailConnectorId() != null) {
            campaign.setEmailConnector(
                    emailConnectorRepository.findById(request.getEmailConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("Email Connector", request.getEmailConnectorId().toString())));
        } else {
            campaign.setEmailConnector(null);
        }

        if (request.getCertifierSourceConnectorId() != null) {
            campaign.setCertifierSourceConnector(
                    certifierSourceConnectorRepository.findById(request.getCertifierSourceConnectorId())
                            .orElseThrow(() -> new ResourceNotFoundException("Certifier Source Connector", request.getCertifierSourceConnectorId().toString())));
        } else {
            campaign.setCertifierSourceConnector(null);
        }

        campaign = campaignRepository.save(campaign);
        log.info("Updated campaign: {}", campaign.getName());
        return campaign;
    }

    @Transactional
    public CampaignRun startCampaignRun(UUID campaignId, CampaignRunCreateRequest runConfig) {
        Campaign campaign = getCampaign(campaignId);

        // Prevent multiple active runs
        long activeRuns = campaignRunRepository.countActiveRunsByCampaignId(campaignId);
        if (activeRuns > 0) {
            throw new edu.virginia.arms.exception.ConflictException(
                    "Campaign already has an active run. Close the existing run first.");
        }

        // Build run-level config: use provided values or fall back to campaign defaults
        CertifierStrategy certifierStrategy = runConfig.getCertifierStrategy() != null
                ? runConfig.getCertifierStrategy()
                : CertifierStrategy.OWNER;
        InterceptBehavior interceptBehavior = runConfig.getInterceptBehavior() != null
                ? runConfig.getInterceptBehavior()
                : InterceptBehavior.ADVISORY;
        RemediationPolicy remediationPolicy = runConfig.getRemediationPolicy() != null
                ? runConfig.getRemediationPolicy()
                : RemediationPolicy.NONE;
        DefaultAction defaultAction = runConfig.getDefaultAction() != null
                ? DefaultAction.valueOf(runConfig.getDefaultAction())
                : DefaultAction.ABSTAIN;
        Integer reminderIntervalDays = runConfig.getReminderIntervalDays() != null
                ? runConfig.getReminderIntervalDays()
                : 7;
        Integer maxReminders = runConfig.getMaxReminders() != null
                ? runConfig.getMaxReminders()
                : 3;
        Boolean autoAssign = runConfig.getAutoAssign() != null
                ? runConfig.getAutoAssign()
                : false;
        Boolean includeSubordinateOrgs = runConfig.getIncludeSubordinateOrgs() != null
                ? runConfig.getIncludeSubordinateOrgs()
                : false;
        LocalDate startDate = runConfig.getStartDate();
        LocalDate endDate = runConfig.getEndDate();
        String emailTemplate = runConfig.getEmailTemplate();

        CampaignRun run = CampaignRun.builder()
                .campaign(campaign)
                .name(campaign.getName() + " - " + Instant.now().toString().substring(0, 10))
                .state("pending")
                .certifierStrategy(certifierStrategy)
                .interceptBehavior(interceptBehavior)
                .remediationPolicy(remediationPolicy)
                .defaultAction(defaultAction)
                .reminderIntervalDays(reminderIntervalDays)
                .maxReminders(maxReminders)
                .autoAssign(autoAssign)
                .includeSubordinateOrgs(includeSubordinateOrgs)
                .startDate(startDate)
                .endDate(endDate)
                .emailTemplate(emailTemplate)
                .build();

        run = campaignRunRepository.save(run);
        // Re-fetch to get the generated runNumber from the DB trigger
        run = campaignRunRepository.findById(run.getId()).orElse(run);
        log.info("Started campaign run: {} (#{}) for campaign: {}", run.getId(), run.getRunNumber(), campaign.getName());
        return run;
    }

    @Transactional
    public CampaignRun getRun(UUID runId) {
        return campaignRunRepository.findById(runId)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("CampaignRun", runId.toString()));
    }

    @Transactional
    public CampaignRun activateRun(UUID runId) {
        CampaignRun run = getRun(runId);
        run.start();
        // Set totalItems to the current campaign scope item count
        // (scope items belong to the campaign, not the run)
        long itemCount = scopeItemRepository.countByCampaignId(run.getCampaign().getId());
        run.setTotalItems((int) itemCount);
        run = campaignRunRepository.save(run);

        log.info("Activated campaign run: {} with {} scope items from campaign {}", runId, itemCount, run.getCampaign().getId());
        return run;
    }

    @Transactional
    public CampaignRun closeRun(UUID runId) {
        CampaignRun run = getRun(runId);
        run.close();
        run = campaignRunRepository.save(run);
        log.info("Closed campaign run: {}", runId);
        return run;
    }

    /**
     * Soft delete a campaign.
     */
    @Transactional
    public Campaign softDeleteCampaign(UUID id) {
        Campaign campaign = getCampaign(id);
        campaign.softDelete();
        campaign = campaignRepository.save(campaign);
        log.info("Soft deleted campaign: {}", campaign.getName());
        auditService.logUpdate("Campaign", campaign.getId(), "system", "System", Map.of(), Map.of("deletedAt", Instant.now()), "Soft delete");
        return campaign;
    }

    /**
     * Record a decision on a scope item.
     */
    @Transactional
    public DecisionResponse recordDecision(UUID scopeItemId, DecisionRequest request) {
        ScopeItem item = scopeItemRepository.findByIdAndDeletedAtIsNull(scopeItemId)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("ScopeItem", scopeItemId.toString()));

        // Check idempotency key
        if (request.getIdempotencyKey() != null) {
            var existing = decisionRepository.findByIdempotencyKey(request.getIdempotencyKey());
            if (existing.isPresent()) {
                log.info("Idempotency key {} already used, returning existing decision", request.getIdempotencyKey());
                Decision e = existing.get();
                return DecisionResponse.builder()
                        .decision(e.getDecision())
                        .certifierId(e.getCertifierId())
                        .comment(e.getComment())
                        .channel(e.getChannel())
                        .build();
            }
        }

        Decision decision = Decision.builder()
                .scopeItemId(item.getId())
                .decision(request.getDecision())
                .certifierId(request.getCertifierId())
                .channel(request.getChannel())
                .comment(request.getComment())
                .decidedAt(Instant.now())
                .idempotencyKey(request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank()
                        ? request.getIdempotencyKey()
                        : UUID.randomUUID().toString())
                .build();

        // Notify the source system FIRST (SARM §5) and confirm the submission before
        // recording anything locally. If the source rejects the decision or is
        // unreachable, dispatchDecision throws and this transaction rolls back so
        // nothing is persisted — the error surfaces to the certifier, who can retry.
        connectorService.dispatchDecision(item, decision);

        decision = decisionRepository.save(decision);
        item.recordDecision(decision);
        item = scopeItemRepository.save(item);

        log.info("Recorded decision '{}' on scope item {}", decision.getDecision(), scopeItemId);
        auditService.logCreate("Decision", decision.getId(), request.getCertifierId(),
                item.getSubjectLabel(), Map.of("decision", decision.getDecision(), "channel", decision.getChannel()));

        return DecisionResponse.builder()
                .decision(decision.getDecision())
                .certifierId(decision.getCertifierId())
                .comment(decision.getComment())
                .channel(decision.getChannel())
                .build();
    }

    /**
     * Bulk attestation: record the same decision on multiple scope items.
     * Scope items are at the campaign level.
     *
     * <p>Each item is notified to the source system FIRST (SARM §5); the local
     * decision is only recorded for items the source confirms. Items the source
     * rejects or that fail to send are left pending and reported back so the
     * certifier can retry them. Successfully-recorded items are not rolled back
     * when a sibling item fails.</p>
     *
     * @return a summary of how many items were recorded vs. failed to send
     */
    @Transactional
    public BulkAttestResult bulkAttest(UUID campaignId, List<UUID> scopeItemIds, String decision, String comment) {
        List<ScopeItem> items = scopeItemRepository.findByIdInAndDeletedAtIsNull(scopeItemIds);
        int recorded = 0;
        List<String> failures = new java.util.ArrayList<>();
        for (ScopeItem item : items) {
            // Ensure the item belongs to the specified campaign
            if (!item.getCampaign().getId().equals(campaignId)) {
                log.warn("Skipping scope item {} — belongs to different campaign", item.getId());
                continue;
            }
            if (!item.isDecided()) {
                Decision d = Decision.builder()
                        .scopeItemId(item.getId())
                        .decision(decision)
                        .comment(comment)
                        .channel("web")
                        .decidedAt(Instant.now())
                        .idempotencyKey(UUID.randomUUID().toString())
                        .build();
                try {
                    // Notify the source FIRST (SARM §5); only record on confirmation.
                    connectorService.dispatchDecision(item, d);
                    d = decisionRepository.save(d);
                    item.recordDecision(d);
                    scopeItemRepository.save(item);
                    recorded++;
                    log.info("Bulk decision '{}' on scope item {}", decision, item.getId());
                } catch (edu.virginia.arms.exception.DecisionNotificationException e) {
                    // Do not record this item locally; leave it pending for retry.
                    failures.add((item.getSubjectLabel() != null ? item.getSubjectLabel() : item.getId().toString())
                            + ": " + e.getMessage());
                    log.warn("Bulk decision for item {} not recorded: {}", item.getId(), e.getMessage());
                }
            }
        }
        log.info("Bulk attested campaign {}: {} recorded, {} failed to send",
                campaignId, recorded, failures.size());
        return new BulkAttestResult(recorded, failures);
    }

    /**
     * Result of a bulk attestation: how many items were confirmed and recorded,
     * and human-readable messages for items the source system rejected or that
     * failed to send (which remain pending for retry).
     */
    public record BulkAttestResult(int recorded, List<String> failures) {
        public boolean hasFailures() {
            return failures != null && !failures.isEmpty();
        }
    }

    /**
     * Fetch scope items from the campaign's connected SARM source for review.
     */
    public List<SarmScopeItem> fetchScopeItemsForCampaign(UUID campaignId) {
        Campaign campaign = getCampaign(campaignId);
        if (campaign.getSarmSourceConnector() == null) {
            throw new IllegalStateException("No SARM source connector configured for this campaign. Edit the campaign to configure one first.");
        }
        return connectorService.fetchScopeItemsForCampaign(campaignId);
    }

    /**
     * Confirm and persist scope items previously fetched for review.
     */
    @Transactional
    public int confirmScopeItems(UUID campaignId, List<SarmScopeItem> sarmItems) {
        return connectorService.confirmScopeItems(campaignId, sarmItems);
    }
}
