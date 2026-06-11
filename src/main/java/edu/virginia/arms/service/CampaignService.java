package edu.virginia.arms.service;

import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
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
    private final ConnectorService connectorService;
    private final AuditService auditService;

    @Transactional
    public Campaign createCampaign(CampaignCreateRequest request) {
        Campaign campaign = Campaign.builder()
                .name(request.getName())
                .description(request.getDescription())
                .campaignType(request.getCampaignType())
                .recurrence(request.getRecurrence())
                .recurrenceDay(request.getRecurrenceDay())
                .certifierStrategy(request.getCertifierStrategy())
                .interceptBehavior(request.getInterceptBehavior())
                .defaultAction(request.getDefaultAction())
                .reminderIntervalDays(request.getReminderIntervalDays())
                .maxReminders(request.getMaxReminders())
                .contextData(request.getContextData())
                .active(true)
                .build();

        if (request.getConnectorId() != null) {
            Connector connector = connectorService.getConnector(UUID.fromString(request.getConnectorId()));
            campaign.setConnector(connector);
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
        campaign.setCampaignType(request.getCampaignType());
        campaign.setCertifierStrategy(request.getCertifierStrategy());
        campaign.setInterceptBehavior(request.getInterceptBehavior());
        campaign.setDefaultAction(request.getDefaultAction());
        campaign.setReminderIntervalDays(request.getReminderIntervalDays());
        campaign.setMaxReminders(request.getMaxReminders());
        if (request.getConnectorId() != null) {
            Connector connector = connectorService.getConnector(UUID.fromString(request.getConnectorId()));
            campaign.setConnector(connector);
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
     * Discovers scope items from the campaign's connected source system.
     * This is where the AE queries the Source System per SARM spec §4.
     */
    private void discoverScopeItems(CampaignRun run) {
        Campaign campaign = run.getCampaign();
        Connector connector = campaign.getConnector();
        if (connector == null) {
            log.warn("No connector configured for campaign {}, skipping scope discovery", campaign.getId());
            return;
        }

        try {
            List<ScopeItem> items = connectorService.discoverScopeItems(connector, campaign);
            items.forEach(item -> {
                item.setCampaignRun(run);
                item = scopeItemRepository.save(item);
                run.getScopeItems().add(item);
            });
            run.setTotalItems(items.size());
            campaignRunRepository.save(run);
            log.info("Discovered {} scope items for run {}", items.size(), run.getId());
        } catch (Exception e) {
            log.error("Failed to discover scope items for run {}: {}", run.getId(), e.getMessage());
            // Don't fail the run — scope discovery is best-effort
        }
    }
}
