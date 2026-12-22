package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.*;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.service.DecisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

/**
 * Certifier-facing Thymeleaf controllers.
 * Provides the certifier experience for reviewing and deciding on scope items.
 */
@Controller
@RequestMapping("/attest")
@RequiredArgsConstructor
public class CertifierController {

    private final ScopeItemRepository scopeItemRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final DecisionService decisionService;

    /**
     * List of pending items assigned to the authenticated user.
     * GET /attest
     */
    @GetMapping
    public String listPendingItems(
            @PageableDefault(size = 25) Pageable pageable,
            Model model,
            Authentication principal) {

        String certifierId = principal.getName();
        Page<ScopeItem> items = scopeItemRepository.findByCertifierAndPending(certifierId, pageable);

        model.addAttribute("items", items);
        model.addAttribute("certifierId", certifierId);
        model.addAttribute("pageTitle", "My Attestation Items");
        return "attest/list";
    }

    /**
     * Single-item detail + decision form.
     * GET /attest/{scopeItemId}
     */
    @GetMapping("/{scopeItemId:[0-9a-fA-F-]+}")
    public String viewScopeItem(
            @PathVariable UUID scopeItemId,
            Model model,
            Authentication principal) {

        ScopeItem item = scopeItemRepository.findByIdAndDeletedAtIsNull(scopeItemId)
                .orElseThrow(() -> new ResourceNotFoundException("ScopeItem", scopeItemId.toString()));

        Decision latestDecision = null;
        if (item.getDecision() != null) {
            latestDecision = item.getDecision();
        }

        model.addAttribute("item", item);
        model.addAttribute("decision", latestDecision);
        model.addAttribute("certifierId", principal.getName());
        // Present ONLY the decision options the Source System declared for this item
        // (§3.3.1); submitting an undeclared value is rejected by the SS with 400.
        model.addAttribute("decisionOptions", item.getDecisionOptions());
        model.addAttribute("decisionLabels", decisionLabels(item));
        model.addAttribute("decisionPrompt", decisionPrompt(item));
        model.addAttribute("pageTitle", "Attest: " + item.getSubjectLabel());
        return "attest/detail";
    }

    /**
     * Submit a decision.
     * POST /attest/{scopeItemId}/decide
     */
    @PostMapping("/{scopeItemId}/decide")
    public String submitDecision(
            @PathVariable UUID scopeItemId,
            @RequestParam String decision,
            @RequestParam(required = false) String comment,
            RedirectAttributes redirectAttributes,
            Authentication principal) {

        DecisionRequest request = new DecisionRequest();
        request.setScopeItemId(scopeItemId);
        request.setDecision(decision);
        request.setCertifierId(principal.getName());
        request.setChannel("web");
        request.setComment(comment);
        // Deterministic idempotency key so a retry after a lost/timed-out response is
        // recognised by the source system as a replay (§5.4) rather than double-submitted.
        request.setIdempotencyKey(UUID.nameUUIDFromBytes(
                (scopeItemId + "|" + principal.getName() + "|" + decision).getBytes()).toString());

        try {
            decisionService.recordDecision(scopeItemId, request);
            redirectAttributes.addFlashAttribute("success", "Decision recorded successfully.");
        } catch (Exception e) {
            // Notify-first: if the source system rejected the decision or was unreachable,
            // nothing was recorded. Surface the error; the item stays pending so the
            // certifier can retry the send.
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/attest/" + scopeItemId;
        }

        return "redirect:/attest";
    }

    // ==================== Decision option helpers ====================

    /**
     * Value -> display-label map for an item's SS-declared decision options, using the
     * SS-provided label (stashed in contextData during discovery) or a humanized value.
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

    private String decisionPrompt(ScopeItem item) {
        Object p = item.getContextData() != null ? item.getContextData().get("_decisionPrompt") : null;
        return p != null ? p.toString() : null;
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
