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
        request.setIdempotencyKey(UUID.randomUUID().toString());

        try {
            decisionService.recordDecision(scopeItemId, request);
            redirectAttributes.addFlashAttribute("success", "Decision recorded successfully.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }

        return "redirect:/attest";
    }

}
