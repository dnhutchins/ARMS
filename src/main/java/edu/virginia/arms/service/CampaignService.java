package edu.virginia.arms.service;

import edu.virginia.arms.exception.ConflictException;
import java.time.ZoneId;
import java.util.Locale;
import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.DefaultAction;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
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
                ? DefaultAction.valueOf(runConfig.getDefaultAction().trim().toUpperCase(Locale.ROOT))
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
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("The end date is before the start date.");
        }
        if (reminderIntervalDays < 0 || maxReminders < 0) {
            throw new IllegalArgumentException("Reminder settings cannot be negative.");
        }
        String defaultDecisionValue = runConfig.getDefaultDecisionValue() == null
                || runConfig.getDefaultDecisionValue().isBlank() ? null : runConfig.getDefaultDecisionValue().trim();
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
                .autoSchedule(!Boolean.FALSE.equals(runConfig.getAutoSchedule()))
                .defaultDecisionValue(defaultDecisionValue)
                .build();

        run = campaignRunRepository.save(run);
        // Re-fetch to get the generated runNumber from the DB trigger
        run = campaignRunRepository.findById(run.getId()).orElse(run);
        log.info("Started campaign run: {} (#{}) for campaign: {}", run.getId(), run.getRunNumber(), campaign.getName());
        return run;
    }

    /** Whether the campaign reads its scope from a source system. */
    @Transactional(readOnly = true)
    public boolean hasSource(UUID campaignId) {
        return getCampaign(campaignId).getSarmSourceConnector() != null;
    }

    /** Whether the campaign has an email connector, and so sends mail. */
    @Transactional(readOnly = true)
    public boolean sendsMail(UUID campaignId) {
        return getCampaign(campaignId).getEmailConnector() != null;
    }

    /** Every decision value the campaign's items offer, for choosing a default at close. */
    @Transactional(readOnly = true)
    public List<String> decisionValues(UUID campaignId) {
        return scopeItemRepository.findByCampaignId(campaignId).stream()
                .filter(item -> item.getDecisionOptions() != null)
                .flatMap(item -> item.getDecisionOptions().stream())
                .distinct().sorted().toList();
    }

    @Transactional
    public CampaignRun getRun(UUID runId) {
        return campaignRunRepository.findById(runId)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("CampaignRun", runId.toString()));
    }

    @Transactional
    public CampaignRun activateRun(UUID runId) {
        CampaignRun run = getRun(runId);
        UUID campaignId = run.getCampaign().getId();
        if (!run.isPending()) {
            throw new ConflictException("Only a pending run can be activated; this one is " + run.getState() + ".");
        }
        if (campaignRunRepository.countActiveRunsByCampaignId(campaignId) > 0) {
            throw new ConflictException("Campaign already has an active run. Close it first.");
        }
        long itemCount = scopeItemRepository.countPendingByCampaignId(campaignId);
        if (itemCount == 0) {
            throw new ConflictException("There is nothing pending to attest. Read scope from the source system first.");
        }

        run.start();
        run.setTotalItems((int) itemCount);
        run = campaignRunRepository.saveAndFlush(run);
        if (run.getEndDate() != null) {
            // Items are due when the run ends. This clears the persistence context, so reload.
            scopeItemRepository.setDueDateForPending(campaignId,
                    run.getEndDate().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant());
            run = getRun(runId);
        }
        log.info("Activated run {} of campaign {} with {} pending items", runId, campaignId, itemCount);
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
     * Fetch scope items from the campaign's connected SARM source for review.
     */
    public SarmClient.ScopeSnapshot fetchScopeItemsForCampaign(UUID campaignId) {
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
