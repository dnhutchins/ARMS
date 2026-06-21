package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.DefaultAction;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service for managing Campaigns and CampaignRuns.
 * Handles campaign CRUD, run lifecycle, and scope item discovery.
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
                .certifierStrategy(request.getCertifierStrategy())
                .interceptBehavior(request.getInterceptBehavior())
                .remediationPolicy(request.getRemediationPolicy())
                .defaultAction(request.getDefaultAction() != null ? DefaultAction.valueOf(request.getDefaultAction()) : null)
                .reminderIntervalDays(request.getReminderIntervalDays())
                .maxReminders(request.getMaxReminders())
                .contextData(request.getContextData())
                .active(true)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .autoAssign(request.getAutoAssign())
                .includeSubordinateOrgs(request.getIncludeSubordinateOrgs())
                .emailTemplate(request.getEmailTemplate())
                .status(request.getStatus() != null ? request.getStatus() : "draft")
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
        if (request.getCertifierStrategy() != null) {
            campaign.setCertifierStrategy(request.getCertifierStrategy());
        }
        if (request.getInterceptBehavior() != null) {
            campaign.setInterceptBehavior(request.getInterceptBehavior());
        }
        if (request.getRemediationPolicy() != null) {
            campaign.setRemediationPolicy(request.getRemediationPolicy());
        }
        if (request.getDefaultAction() != null) {
            campaign.setDefaultAction(DefaultAction.valueOf(request.getDefaultAction()));
        }
        if (request.getReminderIntervalDays() != null) {
            campaign.setReminderIntervalDays(request.getReminderIntervalDays());
        }
        if (request.getMaxReminders() != null) {
            campaign.setMaxReminders(request.getMaxReminders());
        }
        if (request.getStartDate() != null) {
            campaign.setStartDate(request.getStartDate());
        }
        if (request.getEndDate() != null) {
            campaign.setEndDate(request.getEndDate());
        }
        if (request.getAutoAssign() != null) {
            campaign.setAutoAssign(request.getAutoAssign());
        }
        if (request.getIncludeSubordinateOrgs() != null) {
            campaign.setIncludeSubordinateOrgs(request.getIncludeSubordinateOrgs());
        }
        if (request.getEmailTemplate() != null) {
            campaign.setEmailTemplate(request.getEmailTemplate());
        }
        if (request.getStatus() != null) {
            campaign.setStatus(request.getStatus());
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
    public CampaignRun startCampaignRun(UUID campaignId) {
        Campaign campaign = getCampaign(campaignId);

        // Prevent multiple active runs
        long activeRuns = campaignRunRepository.countActiveRunsByCampaignId(campaignId);
        if (activeRuns > 0) {
            throw new edu.virginia.arms.exception.ConflictException(
                    "Campaign already has an active run. Close the existing run first.");
        }

        CampaignRun run = CampaignRun.builder()
                .campaign(campaign)
                .name(campaign.getName() + " - " + Instant.now().toString().substring(0, 10))
                .state("pending")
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
        run = campaignRunRepository.save(run);

        // Discover scope items from the connected source system
        discoverScopeItems(run);

        log.info("Activated campaign run: {}", runId);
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
                .idempotencyKey(request.getIdempotencyKey())
                .build();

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
     */
    @Transactional
    public void bulkAttest(UUID runId, List<UUID> scopeItemIds, String decision, String comment) {
        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("CampaignRun", runId.toString()));

        List<ScopeItem> items = scopeItemRepository.findByIdInAndDeletedAtIsNull(scopeItemIds);
        for (ScopeItem item : items) {
            if (!item.isDecided()) {
                Decision d = Decision.builder()
                        .scopeItemId(item.getId())
                        .decision(decision)
                        .comment(comment)
                        .channel("web")
                        .build();
                d = decisionRepository.save(d);
                item.recordDecision(d);
                scopeItemRepository.save(item);
                log.info("Bulk decision '{}' on scope item {}", decision, item.getId());
            }
        }
        log.info("Bulk attested {} items for run {}", items.size(), runId);
    }

    /**
     * Discovers scope items for a campaign run.
     * Scope items are provided by external systems via API calls to the AE,
     * not through connector relationships on the Campaign entity.
     */
    private void discoverScopeItems(CampaignRun run) {
        // Scope items are now discovered via API calls to the AE,
        // not through a connector relationship on the Campaign.
        // The totalItems will be set when scope items are received.
        log.info("Scope discovery for run {} — waiting for external scope item submissions", run.getId());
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
