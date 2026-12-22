package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.CampaignCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.CampaignUpdateRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.request.DecisionForm;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.dto.response.ScopeItemDelta;
import edu.virginia.arms.dto.response.ScopeItemDeltaItem;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.CampaignType;
import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import edu.virginia.arms.entity.enums.DefaultAction;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.service.CampaignService;
import edu.virginia.arms.service.ConnectorService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpSession;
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
    private final CampaignRunRepository campaignRunRepository;
    private final CampaignRepository campaignRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final DecisionRepository decisionRepository;
    private final ConnectorService connectorService;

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
        CampaignCreateRequest request = new CampaignCreateRequest();
        request.setCampaignType(CampaignType.GROUP_ATTESTATION);
        model.addAttribute("campaignForm", request);
        model.addAttribute("connectors", connectorService.listSarmSourceConnectors());
        model.addAttribute("emailConnectors", connectorService.listEmailConnectors());
        model.addAttribute("certifierConnectors", connectorService.listCertifierSourceConnectors());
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
        if (campaign.getSarmSourceConnector() != null) {
            form.setSarmSourceConnectorId(campaign.getSarmSourceConnector().getId());
        }
        if (campaign.getEmailConnector() != null) {
            form.setEmailConnectorId(campaign.getEmailConnector().getId());
        }
        if (campaign.getCertifierSourceConnector() != null) {
            form.setCertifierSourceConnectorId(campaign.getCertifierSourceConnector().getId());
        }

        model.addAttribute("campaignForm", form);
        model.addAttribute("connectors", connectorService.listSarmSourceConnectors());
        model.addAttribute("emailConnectors", connectorService.listEmailConnectors());
        model.addAttribute("certifierConnectors", connectorService.listCertifierSourceConnectors());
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
    public String campaignDetail(@PathVariable UUID id,
                                 @PageableDefault(size = 10) Pageable pageable,
                                 Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));

        Page<ScopeItem> scopeItems = scopeItemRepository.findByCampaignId(id, pageable);
        long pendingCount = scopeItemRepository.findByCampaignIdAndStatus(id, "pending", Pageable.unpaged()).getTotalElements();
        long decidedCount = scopeItemRepository.findByCampaignIdAndStatus(id, "decided", Pageable.unpaged()).getTotalElements();
        List<ScopeItem> pendingItems = scopeItemRepository.findByCampaignIdAndStatus(id, "pending", Pageable.unpaged()).getContent();

        model.addAttribute("campaign", campaign);
        model.addAttribute("recentRuns", campaignRunRepository.findByCampaignId(id, Pageable.unpaged()).getContent());
        model.addAttribute("confirmedItemCount", scopeItemRepository.countByCampaignId(id));
        model.addAttribute("pendingItemCount", pendingCount);
        model.addAttribute("decidedItemCount", decidedCount);
        model.addAttribute("scopeItems", scopeItems);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("decidedCount", decidedCount);
        model.addAttribute("campaignTypes", List.of("single", "recurring"));
        model.addAttribute("pageTitle", campaign.getName());
        return "campaign-detail";
    }

    /**
     * Create new run form.
     * GET /campaigns/{id}/create-run
     */
    @GetMapping("/{id}/create-run")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String newRunForm(@PathVariable UUID id, Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));

        CampaignRunCreateRequest runConfig = new CampaignRunCreateRequest();
        // Pre-populate from campaign defaults (now stored per-run, so use sensible defaults)
        runConfig.setCertifierStrategy(CertifierStrategy.OWNER);
        runConfig.setInterceptBehavior(InterceptBehavior.ALLOW_DEFERRAL);
        runConfig.setRemediationPolicy(RemediationPolicy.REMEDIATE);
        runConfig.setDefaultAction("abstain");
        runConfig.setReminderIntervalDays(7);
        runConfig.setMaxReminders(3);
        runConfig.setAutoAssign(true);
        runConfig.setIncludeSubordinateOrgs(false);

        model.addAttribute("campaign", campaign);
        model.addAttribute("runConfig", runConfig);
        model.addAttribute("pageTitle", "Create Run for " + campaign.getName());
        return "run-form";
    }

    /**
     * Create a new run (stays in pending state).
     * POST /campaigns/{id}/create-run
     */
    @PostMapping("/{id}/create-run")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String createRun(@PathVariable UUID id,
                           @ModelAttribute("runConfig") CampaignRunCreateRequest runConfig,
                           RedirectAttributes redirectAttributes) {
        try {
            CampaignRun run = campaignService.startCampaignRun(id, runConfig);
            redirectAttributes.addFlashAttribute("message", "Run #" + run.getRunNumber() + " created (pending).");
            return "redirect:/campaigns/runs/" + run.getId() + "/review";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/campaigns/" + id + "/create-run";
        }
    }

    /**
     * Review a pending run before starting it.
     * GET /campaigns/runs/{runId}/review
     */
    @GetMapping("/runs/{runId}/review")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String reviewRun(@PathVariable UUID runId, Model model) {
        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", runId.toString()));

        if (!run.isPending()) {
            // Not pending — just show the run detail page instead
            return "redirect:/campaigns/" + run.getCampaign().getId() + "/runs/" + runId;
        }

        model.addAttribute("run", run);
        model.addAttribute("campaignId", run.getCampaign().getId());
        model.addAttribute("pageTitle", "Review Run #" + run.getRunNumber());
        return "run-review";
    }

    /**
     * Show start/run confirmation page.
     * GET /campaigns/{id}/runs/{runId}/start
     */
    @GetMapping("/{id}/runs/{runId}/start")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String showStartRun(@PathVariable UUID id,
                               @PathVariable UUID runId,
                               Model model) {
        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", runId.toString()));

        model.addAttribute("run", run);
        model.addAttribute("campaignId", id);
        model.addAttribute("pageTitle", "Start Run #" + run.getRunNumber());
        return "start-run";
    }

    /**
     * Start (activate) a pending run.
     * POST /campaigns/{id}/runs/{runId}/start
     */
    @PostMapping("/{id}/runs/{runId}/start")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String startRun(@PathVariable UUID id,
                           @PathVariable UUID runId,
                           RedirectAttributes redirectAttributes) {
        try {
            campaignService.activateRun(runId);
            redirectAttributes.addFlashAttribute("message", "Run #" + runId + " started.");
            return "redirect:/campaigns/" + id + "/runs/" + runId;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Failed to start run: " + e.getMessage());
            return "redirect:/campaigns/runs/" + runId + "/review";
        }
    }

    /**
     * View run detail with scope items.
     * GET /campaigns/{campaignId}/runs/{runId}
     */
    @GetMapping("/{campaignId}/runs/{runId}")
    public String runDetail(@PathVariable UUID runId,
                            @PathVariable UUID campaignId,
                             @RequestParam(required = false) String statusFilter,
                             @RequestParam(required = false) String search,
                             @PageableDefault(size = 25) Pageable pageable,
                             Model model) {

        CampaignRun run = campaignRunRepository.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignRun", runId.toString()));

        // Scope items are at the campaign level, not the run level
        Page<ScopeItem> items = scopeItemRepository.findByCampaignId(campaignId, pageable);
        long pendingCount = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending", Pageable.unpaged()).getTotalElements();
        long decidedCount = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "decided", Pageable.unpaged()).getTotalElements();
        List<ScopeItem> pendingItems = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending", Pageable.unpaged()).getContent();

        model.addAttribute("campaignId", campaignId);
        model.addAttribute("runId", runId);
        model.addAttribute("state", run.getState());
        model.addAttribute("run", run);
        model.addAttribute("runs", java.util.List.of(run));
        model.addAttribute("items", items);
        model.addAttribute("totalPages", items.getTotalPages());
        model.addAttribute("page", items.getNumber());
        model.addAttribute("pageSize", items.getSize());
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("decidedCount", decidedCount);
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

        List<Decision> decisions = decisionRepository.findByScopeItemId(id);

        model.addAttribute("scopeItem", item);
        model.addAttribute("decisions", decisions);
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
        // Present ONLY the decision options the Source System declared for this item
        // (§3.3.1). Submitting a value the SS did not declare is rejected with 400.
        model.addAttribute("decisionOptions", item.getDecisionOptions());
        model.addAttribute("decisionLabels", decisionLabels(item));
        model.addAttribute("decisionPrompt", decisionPrompt(item));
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
            updateRequest.setSarmSourceConnectorId(request.getSarmSourceConnectorId());
            updateRequest.setEmailConnectorId(request.getEmailConnectorId());
            updateRequest.setCertifierSourceConnectorId(request.getCertifierSourceConnectorId());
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
                                  @ModelAttribute("decisionForm") DecisionRequest request,
                                  Authentication principal,
                                  RedirectAttributes redirectAttributes) {
        // certifierId is set server-side from the authenticated principal, so we do
        // not use @Valid here (which would fail on the server-set fields). Validate
        // only the fields the form actually submits.
        if (request.getDecision() == null || request.getDecision().isBlank()) {
            redirectAttributes.addFlashAttribute("error", "Validation failed: Decision is required");
            return "redirect:/campaigns/scope-items/" + id;
        }
        try {
            request.setScopeItemId(id);
            request.setCertifierId(principal.getName());
            // Deterministic idempotency key so a retry after a lost/timed-out response is
            // recognised by the source system as a replay (§5.4), not double-submitted.
            request.setIdempotencyKey(UUID.nameUUIDFromBytes(
                    (id + "|" + principal.getName() + "|" + request.getDecision()).getBytes()).toString());
            DecisionResponse result = campaignService.recordDecision(id, request);
            redirectAttributes.addFlashAttribute("message", "Decision recorded: " + result.getDecision());
            return "redirect:/campaigns/scope-items/" + id;
        } catch (Exception e) {
            // Notify-first: the source system rejected the decision or was unreachable,
            // so nothing was recorded. The item stays pending; the certifier can retry.
            redirectAttributes.addFlashAttribute("error", "Failed to record decision: " + e.getMessage());
            return "redirect:/campaigns/scope-items/" + id;
        }
    }

    /**
     * Bulk attestation page.
     * GET /attest/bulk
     */
    @GetMapping("/attest/bulk")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CERTIFIER')")
    public String bulkAttest(@RequestParam UUID campaignId,
                              @RequestParam(required = false) String statusFilter,
                              @PageableDefault(size = 25) Pageable pageable,
                              Model model) {
        // Scope items are at the campaign level, not the run level
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        Page<ScopeItem> items;
        if ("decided".equals(statusFilter)) {
            items = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "decided", pageable);
        } else {
            items = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending", pageable);
        }

        // Find the active run for this campaign (if any)
        List<CampaignRun> activeRuns = campaignRunRepository.findByCampaignIdAndState(campaignId, "active");
        CampaignRun run = activeRuns.isEmpty() ? null : activeRuns.get(0);

        model.addAttribute("campaignId", campaignId);
        model.addAttribute("campaign", campaign);
        model.addAttribute("run", run);
        model.addAttribute("items", items);
        model.addAttribute("totalPages", items.getTotalPages());
        model.addAttribute("page", items.getNumber());
        model.addAttribute("pageSize", items.getSize());
        model.addAttribute("statusFilter", statusFilter);
        // For bulk apply, only offer decision values that EVERY pending item accepts
        // (intersection of each item's SS-declared options), so one bulk value can't be
        // rejected by the source for a subset of items (§3.3.1).
        List<ScopeItem> pendingItems = scopeItemRepository.findByCampaignIdAndStatus(campaignId, "pending");
        model.addAttribute("decisionOptions", commonDecisionOptions(pendingItems));
        model.addAttribute("pageTitle", "Bulk Attestation: " + campaign.getName());
        return "attest/bulk";
    }

    /**
     * Bulk attestation submission.
     * POST /attest/bulk
     */
    @PostMapping("/attest/bulk")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CERTIFIER')")
    public String bulkAttestSubmit(@RequestParam UUID campaignId,
                                    @RequestParam List<String> scopeItemIds,
                                    @RequestParam String decision,
                                    @RequestParam(required = false) String comment,
                                    RedirectAttributes redirectAttributes) {
        try {
            List<UUID> ids = scopeItemIds.stream()
                    .map(UUID::fromString)
                    .toList();
            CampaignService.BulkAttestResult result = campaignService.bulkAttest(campaignId, ids, decision, comment);
            if (result.hasFailures()) {
                redirectAttributes.addFlashAttribute("error",
                        result.recorded() + " item(s) recorded; " + result.failures().size()
                        + " could not be sent to the source system and remain pending — please retry. "
                        + String.join(" | ", result.failures()));
            } else {
                redirectAttributes.addFlashAttribute("message",
                        "Bulk attestation complete for " + result.recorded() + " items.");
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/attest/bulk?campaignId=" + campaignId;
    }

    /**
     * Close a campaign run (transition to completed).
     * POST /admin/campaigns/{campaignId}/runs/{runId}/close
     */
    @PostMapping(value = "/{campaignId}/runs/{runId}/close", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String adminCloseRun(@PathVariable UUID campaignId,
                           @PathVariable UUID runId,
                           RedirectAttributes redirectAttributes) {
        try {
            CampaignRun run = campaignRunRepository.findById(runId)
                    .orElseThrow(() -> new IllegalArgumentException("Campaign run not found"));
            campaignService.closeRun(runId);
            redirectAttributes.addFlashAttribute("message", "Campaign run #" + run.getRunNumber() + " closed.");
            return "redirect:/admin/campaigns/" + campaignId;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Close failed: " + e.getMessage());
            return "redirect:/admin/campaigns/" + campaignId;
        }
    }

    // ==================== Scope Item Management ====================

    /**
     * Read scope items from the campaign's connected SARM source and compute delta.
     * POST /campaigns/{id}/read-from-source
     */
    @PostMapping("/{id}/read-from-source")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String readFromSource(@PathVariable UUID id,
                                 RedirectAttributes redirectAttributes,
                                 HttpSession session) {
        try {
            List<SarmScopeItem> sourceItems = campaignService.fetchScopeItemsForCampaign(id);

            // Compute the delta between local DB and source
            ScopeItemDelta delta = connectorService.computeScopeItemDelta(id, sourceItems);

            // Store both the source items and the delta in session
            session.setAttribute("sourceScopeItems", sourceItems);
            session.setAttribute("scopeItemDelta", delta);

            redirectAttributes.addFlashAttribute("message",
                    "Read from source: " + sourceItems.size() + " items found. "
                    + delta.getNewItems().size() + " new, "
                    + delta.getRemovedItems().size() + " removed, "
                    + delta.getChangedItems().size() + " changed"
                    + (delta.getRetainedItems().isEmpty() ? "."
                        : ", " + delta.getRetainedItems().size() + " retained (no longer at source, kept for decision record)."));
            return "redirect:/campaigns/" + id + "/manage-items";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Read from source failed: " + e.getMessage());
            return "redirect:/campaigns/" + id + "/manage-items";
        }
    }

    /**
     * Show scope item management page for a campaign with delta view.
     * GET /campaigns/{id}/manage-items
     */
    @GetMapping("/{id}/manage-items")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String manageItems(@PathVariable UUID id,
                              HttpSession session,
                              Model model) {
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", id.toString()));

        // Load items already persisted in the database
        List<ScopeItem> dbItems = scopeItemRepository.findByCampaignId(id);

        // Try to get delta from session (computed by readFromSource)
        @SuppressWarnings("unchecked")
        ScopeItemDelta delta = (ScopeItemDelta) session.getAttribute("scopeItemDelta");

        // Fallback: if no delta in session, compute a basic view
        if (delta == null) {
            // No delta available — show DB items and empty delta sections
            delta = ScopeItemDelta.builder()
                    .newItems(List.of())
                    .removedItems(List.of())
                    .changedItems(List.of())
                    .unchangedItems(dbItems.stream()
                            .map(item -> ScopeItemDeltaItem.builder()
                                    .sourceId(item.getSourceId())
                                    .subjectLabel(item.getSubjectLabel())
                                    .subjectId(item.getSubjectId())
                                    .resourceLabel(item.getResourceLabel())
                                    .resourceId(item.getResourceId())
                                    .certifierHint(item.getCertifierHint())
                                    .localStatus(item.getStatus())
                                    .localDecision(item.getDecision() != null ? item.getDecision().getDecision() : null)
                                    .build())
                            .toList())
                    .build();
        }

        model.addAttribute("campaign", campaign);
        model.addAttribute("delta", delta);
        model.addAttribute("dbItems", dbItems);
        model.addAttribute("confirmedItemCount", scopeItemRepository.countByCampaignId(id));
        if (campaign.getSarmSourceConnector() != null) {
            model.addAttribute("connectorName", campaign.getSarmSourceConnector().getName());
        }
        model.addAttribute("pageTitle", "Manage Scope Items: " + campaign.getName());
        return "campaign-retrieve-items";
    }

    /**
     * Read scope items from the campaign's connected SARM source (legacy alias).
     * POST /campaigns/{id}/retrieve-items
     */
    @PostMapping("/{id}/retrieve-items")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String doRetrieveItems(@PathVariable UUID id,
                                  RedirectAttributes redirectAttributes,
                                  HttpSession session) {
        return readFromSource(id, redirectAttributes, session);
    }

    /**
     * Confirm and apply the scope item delta to the database.
     * POST /campaigns/{id}/confirm
     */
    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String confirmItems(@PathVariable UUID id,
                               HttpSession session,
                               RedirectAttributes redirectAttributes) {
        @SuppressWarnings("unchecked")
        ScopeItemDelta delta = (ScopeItemDelta) session.getAttribute("scopeItemDelta");
        @SuppressWarnings("unchecked")
        List<SarmScopeItem> sourceItems = (List<SarmScopeItem>) session.getAttribute("sourceScopeItems");

        if (delta == null) {
            redirectAttributes.addFlashAttribute("error", "No delta available. Read from source first.");
            return "redirect:/campaigns/" + id;
        }

        if (delta.isUnchanged()) {
            redirectAttributes.addFlashAttribute("message", "No changes detected — nothing to sync.");
            session.removeAttribute("scopeItemDelta");
            session.removeAttribute("sourceScopeItems");
            return "redirect:/campaigns/" + id;
        }

        try {
            // Apply the delta: add new, remove deleted, update changed
            ScopeItemDelta applied = connectorService.applyScopeItemDelta(id, delta);

            // Also do a full confirm for new items (the apply method skips new items for now)
            int fullCount = campaignService.confirmScopeItems(id, sourceItems != null ? sourceItems : List.of());

            // Clear session
            session.removeAttribute("scopeItemDelta");
            session.removeAttribute("sourceScopeItems");

            redirectAttributes.addFlashAttribute("message",
                    "Sync applied: " + applied.getNewItems().size() + " added, "
                    + applied.getRemovedItems().size() + " removed, "
                    + applied.getChangedItems().size() + " changed"
                    + (applied.getRetainedItems().isEmpty() ? "."
                        : ", " + applied.getRetainedItems().size() + " retained."));
            return "redirect:/campaigns/" + id;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Sync failed: " + e.getMessage());
            return "redirect:/campaigns/" + id + "/manage-items";
        }
    }

    /**
     * Discard pending scope items without persisting.
     * POST /campaigns/{id}/discard
     */
    @PostMapping("/{id}/discard")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String discardItems(@PathVariable UUID id,
                               HttpSession session,
                               RedirectAttributes redirectAttributes) {
        session.removeAttribute("pendingScopeItems");
        redirectAttributes.addFlashAttribute("message", "Pending scope items discarded.");
        return "redirect:/campaigns/" + id;
    }

    /**
     * Legacy alias: confirm scope items.
     * POST /campaigns/{id}/confirm-items
     */
    @PostMapping("/{id}/confirm-items")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String confirmItemsLegacy(@PathVariable UUID id,
                                     HttpSession session,
                                     RedirectAttributes redirectAttributes) {
        return confirmItems(id, session, redirectAttributes);
    }

    /**
     * Legacy alias: discard scope items.
     * POST /campaigns/{id}/discard-items
     */
    @PostMapping("/{id}/discard-items")
    @PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER')")
    public String discardItemsLegacy(@PathVariable UUID id,
                                     HttpSession session,
                                     RedirectAttributes redirectAttributes) {
        return discardItems(id, session, redirectAttributes);
    }

    // ==================== Decision option helpers ====================

    /**
     * Value -> display-label map for an item's SS-declared decision options.
     * Uses the SS-provided label (stashed in contextData as {@code _decisionOptionLabels}
     * during discovery) when available, otherwise humanizes the raw value.
     */
    private java.util.Map<String, String> decisionLabels(ScopeItem item) {
        java.util.Map<String, String> labels = new java.util.LinkedHashMap<>();
        Object stashed = item.getContextData() != null ? item.getContextData().get("_decisionOptionLabels") : null;
        java.util.Map<?, ?> ssLabels = (stashed instanceof java.util.Map) ? (java.util.Map<?, ?>) stashed : java.util.Map.of();
        List<String> options = item.getDecisionOptions() != null ? item.getDecisionOptions() : List.of();
        for (String value : options) {
            Object label = ssLabels.get(value);
            labels.put(value, label != null ? label.toString() : humanize(value));
        }
        return labels;
    }

    /** Source-System-provided decision prompt/question for the item, if any. */
    private String decisionPrompt(ScopeItem item) {
        Object p = item.getContextData() != null ? item.getContextData().get("_decisionPrompt") : null;
        return p != null ? p.toString() : null;
    }

    /**
     * Intersection of decision-option values across all given items, preserving the
     * order of the first item. A bulk decision must be valid for every item it targets.
     */
    private List<String> commonDecisionOptions(List<ScopeItem> items) {
        if (items == null || items.isEmpty()) return List.of();
        List<String> common = new java.util.ArrayList<>(
                items.get(0).getDecisionOptions() != null ? items.get(0).getDecisionOptions() : List.of());
        for (ScopeItem item : items) {
            List<String> opts = item.getDecisionOptions() != null ? item.getDecisionOptions() : List.of();
            common.retainAll(opts);
        }
        return common;
    }

    private String humanize(String value) {
        if (value == null || value.isBlank()) return value;
        String[] parts = value.replace('_', ' ').replace('-', ' ').trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) sb.append(part.substring(1));
        }
        return sb.toString();
    }
}
