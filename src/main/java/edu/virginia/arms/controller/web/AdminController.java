package edu.virginia.arms.controller.web;

import edu.virginia.arms.entity.*;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.*;
import edu.virginia.arms.service.AuditService;
import edu.virginia.arms.service.CampaignService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Admin-facing Thymeleaf controllers.
 * Provides campaign management, run reports, and audit log access.
 */
@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER') or hasRole('AUDITOR')")
public class AdminController {

    private final CampaignService campaignService;
    private final CampaignRepository campaignRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;
    private final ConnectorRepository connectorRepository;
    private final AuditService auditService;
    private final edu.virginia.arms.repository.CommunicationLogRepository communicationLogRepository;

    /**
     * Campaign list page.
     * GET /admin/campaigns
     */
    @GetMapping("/campaigns")
    public String listCampaigns(@PageableDefault(size = 25) Pageable pageable, Model model) {
        model.addAttribute("campaigns", campaignRepository.findByActiveTrueAndDeletedAtIsNull(pageable));
        model.addAttribute("pageTitle", "Campaign Management");
        return "admin/campaigns";
    }

    /**
     * Campaign detail / run history.
     * GET /admin/campaigns/{id}/runs
     */
    @GetMapping("/campaigns/{id}/runs")
    public String campaignRuns(@PathVariable UUID id,
                                @PageableDefault(size = 25) Pageable pageable,
                                Model model) {
        var campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));
        model.addAttribute("campaign", campaign);
        model.addAttribute("runs", campaignRunRepository.findByCampaignId(id, pageable));
        model.addAttribute("pageTitle", "Campaign: " + campaign.getName());
        return "admin/campaign-runs";
    }

    /**
     * Single-pane-of-glass report for a campaign run.
     * GET /admin/runs/{id}/report
     */
    @GetMapping("/runs/{id}/report")
    public String runReport(@PathVariable UUID id, Model model) {
        CampaignRun run = campaignRunRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", id.toString()));
        UUID campaignId = run.getCampaign().getId();

        // Scope items are at the campaign level, not the run level
        long totalItems = scopeItemRepository.countByCampaignId(campaignId);
        long pendingItems = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending", Pageable.unpaged()).getTotalElements();
        long decidedItems = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "decided", Pageable.unpaged()).getTotalElements();

        model.addAttribute("run", run);
        model.addAttribute("campaignId", campaignId);
        model.addAttribute("totalItems", totalItems);
        model.addAttribute("pendingItems", pendingItems);
        model.addAttribute("decidedItems", decidedItems);
        model.addAttribute("messages", communicationLogRepository.findByCampaignRunId(run.getId()));
        model.addAttribute("pageTitle", "Run Report: " + run.getName());
        return "admin/run-report";
    }

    /**
     * List all connectors.
     * GET /connectors
     */
    @GetMapping("/connectors")
    public String listConnectors(Model model) {
        model.addAttribute("connectors", connectorRepository.findByActiveTrueAndDeletedAtIsNull());
        model.addAttribute("pageTitle", "Connectors");
        return "connectors";
    }

    /**
     * Searchable audit log.
     * GET /admin/audit
     */
    @GetMapping("/audit")
    public String auditLog(
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actorId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'") Instant from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'") Instant to,
            @PageableDefault(size = 50) Pageable pageable,
            Model model) {

        model.addAttribute("auditLog", auditService.search(entityType, action, actorId, from, to, pageable));
        Map<String, Object> filters = new HashMap<>();
        filters.put("entityType", entityType);
        filters.put("action", action);
        filters.put("actorId", actorId);
        filters.put("from", from);
        filters.put("to", to);
        model.addAttribute("filters", filters);
        model.addAttribute("pageTitle", "Audit Log");
        return "admin/audit";
    }
}
