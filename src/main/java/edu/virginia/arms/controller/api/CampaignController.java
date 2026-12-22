package edu.virginia.arms.controller.api;

import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.entity.RemediationDispatch;
import java.util.Map;
import edu.virginia.arms.service.ConnectorService;
import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.service.CampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * REST API for Campaign management.
 * All paths under /arms/api/v1/campaigns.
 */
@RestController("apiCampaignController")
@RequestMapping("/arms/api/v1/campaigns")
@RequiredArgsConstructor
@Tag(name = "Campaign API", description = "Campaign management endpoints")
@PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
public class CampaignController {

    private final CampaignService campaignService;
    private final ConnectorService connectorService;
    private final RemediationDispatchRepository remediationDispatchRepository;

    @Operation(summary = "List all active campaigns")
    @GetMapping
    public Page<Campaign> listCampaigns(@PageableDefault(size = 100) Pageable pageable) {
        return campaignService.listCampaigns(pageable);
    }

    @Operation(summary = "Create a new campaign")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<Campaign> createCampaign(@Valid @RequestBody CampaignCreateRequest request) {
        Campaign campaign = campaignService.createCampaign(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(campaign);
    }

    @Operation(summary = "Get a campaign by ID")
    @GetMapping("/{id}")
    public Campaign getCampaign(@PathVariable UUID id) {
        return campaignService.getCampaign(id);
    }

    @Operation(summary = "Update a campaign")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public Campaign updateCampaign(@PathVariable UUID id, @Valid @RequestBody CampaignUpdateRequest request) {
        return campaignService.updateCampaign(id, request);
    }

    @Operation(summary = "Read scope from the campaign's SARM source and apply it")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    @PostMapping("/{id}/sync")
    public Map<String, Object> syncScope(@PathVariable UUID id) {
        return Map.of("campaignId", id, "items", connectorService.syncCampaign(id));
    }

    @Operation(summary = "List decisions sent to the source system and whether each is confirmed")
    @GetMapping("/{id}/dispatches")
    public Page<RemediationDispatch> listDispatches(@PathVariable UUID id,
                                                    @PageableDefault(size = 100) Pageable pageable) {
        return remediationDispatchRepository.findByCampaignId(id, pageable);
    }

    @Operation(summary = "Start a new run for a campaign")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    @PostMapping("/{id}/runs")
    public ResponseEntity<CampaignRun> startRun(@PathVariable UUID id,
                                                 @RequestBody(required = false) CampaignRunCreateRequest runConfig) {
        CampaignRunCreateRequest config = runConfig != null ? runConfig : new CampaignRunCreateRequest();
        CampaignRun run = campaignService.startCampaignRun(id, config);
        return ResponseEntity.status(HttpStatus.CREATED).body(run);
    }

    @Operation(summary = "Activate a campaign run")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/runs/{runId}/activate")
    public CampaignRun activateRun(@PathVariable UUID id, @PathVariable UUID runId) {
        return campaignService.activateRun(runId);
    }

    @Operation(summary = "Close a campaign run")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    @PostMapping("/{id}/runs/{runId}/close")
    public CampaignRun closeRun(@PathVariable UUID id, @PathVariable UUID runId) {
        return campaignService.closeRun(runId);
    }
}
