package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.request.DecisionForm;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ConnectorRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.service.CampaignService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;

/**
 * Web-facing Thymeleaf controllers for campaign management.
 * Provides the main navigation pages under /campaigns.
 */
@Controller("webCampaignController")
@RequestMapping("/campaigns")
@RequiredArgsConstructor
public class CampaignController {

    private final CampaignService campaignService;
    private final CampaignRepository campaignRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final ConnectorRepository connectorRepository;
    private final DecisionRepository decisionRepository;

    /**
     * List all active campaigns.
     * GET /campaigns
     */
    @GetMapping
    public String listCampaigns(Model model) {
        model.addAttribute("campaigns", campaignRepository.findByActiveTrueAndDeletedAtIsNull(Pageable.unpaged()).getContent());
        model.addAttribute("pageTitle", "Campaigns");
        return "campaigns";
    }

    /**
     * Create new campaign form.
     * GET /campaigns/new
     */
    @GetMapping("/new")
    @PreAuthorize("hasRole('ADMIN')")
    public String newCampaignForm(Model model) {
        model.addAttribute("campaignForm", new CampaignCreateRequest());
        model.addAttribute("connectors", connectorRepository.findByActiveTrueAndDeletedAtIsNull());
        model.addAttribute("pageTitle", "Create Campaign");
        return "campaign-form";
    }

    /**
     * Edit campaign form.
     * GET /campaigns/{id}/form
     */
    @GetMapping("/{id}/form")
    @PreAuthorize("hasRole('ADMIN')")
    public String editCampaignForm(@PathVariable UUID id, Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));

        CampaignCreateRequest form = new CampaignCreateRequest();
        form.setId(campaign.getId());
        form.setName(campaign.getName());
        form.setDescription(campaign.getDescription());
        form.setCampaignType(campaign.getCampaignType());
        form.setCertifierStrategy(campaign.getCertifierStrategy());
        form.setInterceptBehavior(campaign.getInterceptBehavior());
        form.setDefaultAction(campaign.getDefaultAction());
        form.setReminderIntervalDays(campaign.getReminderIntervalDays());
        form.setMaxReminders(campaign.getMaxReminders());
        if (campaign.getConnector() != null) {
            form.setConnectorId(campaign.getConnector().getId().toString());
        }
        form.setActive(campaign.getActive());

        model.addAttribute("campaignForm", form);
        model.addAttribute("connectors", connectorRepository.findByActiveTrueAndDeletedAtIsNull());
        model.addAttribute("action", "/campaigns/" + id);
        model.addAttribute("pageTitle", "Edit: " + campaign.getName());
        return "campaign-form";
    }

    /**
     * Create a new campaign.
     * POST /campaigns
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public String createCampaign(@ModelAttribute("campaignForm") CampaignCreateRequest request,
                                  RedirectAttributes redirectAttributes) {
        try {
            Campaign campaign = campaignService.createCampaign(request);
            redirectAttributes.addFlashAttribute("message", "Campaign '" + campaign.getName() + "' created.");
            return "redirect:/campaigns";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/campaigns/new";
        }
    }

    /**
     * View campaign detail and run history.
     * GET /campaigns/{id}
     */
    @GetMapping("/{id}")
    public String campaignDetail(@PathVariable UUID id, Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));

        model.addAttribute("campaign", campaign);
        model.addAttribute("recentRuns", campaignRunRepository.findByCampaignId(id, Pageable.unpaged()).getContent());
        model.addAttribute("campaignTypes", List.of("single", "recurring"));
        model.addAttribute("pageTitle", campaign.getName());
        return "campaign-detail";
    }

    /**
     * Start new run form.
     * GET /campaigns/{id}/start-run
     */
    @GetMapping("/{id}/start-run")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String newRunForm(@PathVariable UUID id, Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));
        model.addAttribute("campaign", campaign);
        model.addAttribute("pageTitle", "Start Run for " + campaign.getName());
        return "run-form";
    }

    /**
     * Start a new run.
     * POST /campaigns/{id}/start-run
     */
    @PostMapping("/{id}/start-run")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String startRun(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            CampaignRun run = campaignService.startCampaignRun(id);
            redirectAttributes.addFlashAttribute("message", "Run #" + run.getName() + " started.");
            return "redirect:/campaigns/" + id;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/campaigns/" + id;
        }
    }

    /**
     * View run detail with scope items.
     * GET /campaigns/runs/{id}
     */
    @GetMapping("/runs/{id}")
    public String runDetail(@PathVariable UUID id,
                             @RequestParam(required = false) String statusFilter,
                             @RequestParam(required = false) String search,
                             @PageableDefault(size = 25) Pageable pageable,
                             Model model) {

        CampaignRun run = campaignRunRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", id.toString()));

        Page<ScopeItem> items = scopeItemRepository.findByCampaignRunId(id, pageable);

        model.addAttribute("runId", id);
        model.addAttribute("state", run.getState());
        model.addAttribute("run", run);
        model.addAttribute("runs", java.util.List.of(run));
        model.addAttribute("items", items);
        model.addAttribute("totalPages", items.getTotalPages());
        model.addAttribute("page", items.getNumber());
        model.addAttribute("pageSize", items.getSize());
        model.addAttribute("pageTitle", "Run #" + run.getName());
        return "run-detail";
    }

    /**
     * Scope item detail page.
     * GET /scope-items/{id}
     */
    @GetMapping("/scope-items/{id}")
    public String scopeItemDetail(@PathVariable UUID id, Model model) {
        var item = scopeItemRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException("ScopeItem", id.toString()));

        model.addAttribute("scopeItem", item);
        model.addAttribute("pageTitle", "Scope Item: " + item.getSubjectLabel());
        return "scope-item-detail";
    }

    /**
     * Scope item decision form.
     * GET /scope-items/{id}/decision-form
     */
    @GetMapping("/scope-items/{id}/decision-form")
    public String scopeItemDecide(@PathVariable UUID id, Model model) {
        var item = scopeItemRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException("ScopeItem", id.toString()));

        Decision decision = decisionRepository.findLatestForScopeItem(id).orElse(null);

        DecisionForm decisionForm = DecisionForm.builder()
                .scopeItemId(id)
                .channel("web")
                .idempotencyKey(UUID.randomUUID().toString())
                .build();

        model.addAttribute("scopeItem", item);
        model.addAttribute("decision", decision);
        model.addAttribute("decisionForm", decisionForm);
        model.addAttribute("decisionOptions", List.of("APPROVE", "REVOKE", "REMOVE", "DEFER", "ABSTAIN"));
        model.addAttribute("pageTitle", "Decide: " + item.getSubjectLabel());
        return "scope-item-decision";
    }

    /**
     * Update campaign.
     * PUT /campaigns/{id}
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public String updateCampaign(@PathVariable UUID id,
                                  @Valid @ModelAttribute("campaignForm") CampaignCreateRequest request,
                                  RedirectAttributes redirectAttributes) {
        try {
            CampaignUpdateRequest updateRequest = new CampaignUpdateRequest();
            updateRequest.setName(request.getName());
            updateRequest.setDescription(request.getDescription());
            updateRequest.setCampaignType(request.getCampaignType());
            updateRequest.setCertifierStrategy(request.getCertifierStrategy());
            updateRequest.setInterceptBehavior(request.getInterceptBehavior());
            updateRequest.setDefaultAction(request.getDefaultAction());
            updateRequest.setReminderIntervalDays(request.getReminderIntervalDays());
            updateRequest.setMaxReminders(request.getMaxReminders());
            updateRequest.setConnectorId(request.getConnectorId());
            Campaign campaign = campaignService.updateCampaign(id, updateRequest);
            redirectAttributes.addFlashAttribute("message", "Campaign '" + campaign.getName() + "' updated.");
            return "redirect:/campaigns/" + id;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/campaigns/" + id;
        }
    }

    /**
     * Soft delete campaign.
     * POST /campaigns/{id}/delete
     */
    @PostMapping("/{id}/delete")
    @PreAuthorize("hasRole('ADMIN')")
    public String deleteCampaign(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            campaignService.softDeleteCampaign(id);
            redirectAttributes.addFlashAttribute("message", "Campaign deleted.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/campaigns";
    }

    /**
     * Show close run confirmation page.
     * GET /campaigns/{id}/runs/{runId}/close
     */
    @GetMapping("/{id}/runs/{runId}/close")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String showCloseRun(@PathVariable UUID id,
                                @PathVariable UUID runId,
                                Model model) {
        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", runId.toString()));
        model.addAttribute("run", run);
        model.addAttribute("campaignId", id);
        model.addAttribute("pageTitle", "Close Run #" + run.getRunNumber());
        return "close-run";
    }

    /**
     * Close a campaign run.
     * POST /campaigns/{id}/runs/{runId}/close
     */
    @PostMapping("/{id}/runs/{runId}/close")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String closeRun(@PathVariable UUID id,
                            @PathVariable UUID runId,
                            RedirectAttributes redirectAttributes) {
        try {
            campaignService.closeRun(runId);
            redirectAttributes.addFlashAttribute("message", "Run closed.");
            return "redirect:/campaigns/" + id;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/campaigns/" + id + "/runs/" + runId;
        }
    }

    /**
     * Record a decision on a scope item via POST form.
     * POST /scope-items/{id}/record-decision
     */
    @PostMapping("/scope-items/{id}/record-decision")
    public String recordDecision(@PathVariable UUID id,
                                  @Valid @ModelAttribute("decisionForm") DecisionRequest request,
                                  RedirectAttributes redirectAttributes) {
        try {
            request.setScopeItemId(id);
            DecisionResponse result = campaignService.recordDecision(id, request);
            redirectAttributes.addFlashAttribute("message", "Decision recorded: " + result.getDecision());
            return "redirect:/scope-items/" + id;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/scope-items/" + id + "/decision-form";
        }
    }

    /**
     * Bulk attestation page.
     * GET /attest/bulk
     */
    @GetMapping("/attest/bulk")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CERTIFIER')")
    public String bulkAttest(@RequestParam UUID runId,
                              @RequestParam(required = false) String statusFilter,
                              @PageableDefault(size = 25) Pageable pageable,
                              Model model) {
        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", runId.toString()));

        Page<ScopeItem> items;
        if ("decided".equals(statusFilter)) {
            items = scopeItemRepository.findByCampaignRunIdAndStatus(runId, "decided", pageable);
        } else {
            items = scopeItemRepository.findByCampaignRunIdAndStatus(runId, "pending", pageable);
        }

        model.addAttribute("runId", runId);
        model.addAttribute("run", run);
        model.addAttribute("items", items);
        model.addAttribute("totalPages", items.getTotalPages());
        model.addAttribute("page", items.getNumber());
        model.addAttribute("pageSize", items.getSize());
        model.addAttribute("statusFilter", statusFilter);
        model.addAttribute("decisionOptions", List.of("approve", "revoke", "remove", "defer", "abstain"));
        model.addAttribute("pageTitle", "Bulk Attestation: Run #" + run.getName());
        return "attest/bulk";
    }

    /**
     * Bulk attestation submission.
     * POST /attest/bulk
     */
    @PostMapping("/attest/bulk")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CERTIFIER')")
    public String bulkAttestSubmit(@RequestParam UUID runId,
                                    @RequestParam List<String> scopeItemIds,
                                    @RequestParam String decision,
                                    @RequestParam(required = false) String comment,
                                    RedirectAttributes redirectAttributes) {
        try {
            List<UUID> ids = scopeItemIds.stream()
                    .map(UUID::fromString)
                    .toList();
            campaignService.bulkAttest(runId, ids, decision, comment);
            redirectAttributes.addFlashAttribute("message", "Bulk attestation complete for " + ids.size() + " items.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/attest/bulk?runId=" + runId;
    }
}
