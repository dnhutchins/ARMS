package edu.virginia.arms.controller.web;

import org.springframework.security.access.AccessDeniedException;
import edu.virginia.arms.service.DecisionOptions;
import edu.virginia.arms.service.CertifierIdentityService;
import edu.virginia.arms.security.DecisionActor;
import java.time.Instant;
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
    private final CertifierIdentityService certifierIdentity;

    /**
     * List of pending items assigned to the authenticated user.
     * GET /attest
     */
    @GetMapping
    public String listPendingItems(
            @PageableDefault(size = 25) Pageable pageable,
            Model model,
            Authentication principal) {

        String certifierId = certifierIdentity.identifierFor(principal.getName());
        Page<ScopeItem> items = scopeItemRepository.findPendingForCertifier(certifierId, pageable);

        model.addAttribute("items", items);
        model.addAttribute("certifierId", certifierId);
        model.addAttribute("now", Instant.now());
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

        boolean assigned = certifierIdentity.identifierFor(principal.getName()).equals(item.getAssignedCertifierId());
        boolean admin = DecisionActor.from(principal).admin();
        if (!assigned && !admin) {
            throw new AccessDeniedException("This item is not assigned to you.");
        }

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
        model.addAttribute("decisionLabels", DecisionOptions.labels(item));
        model.addAttribute("decisionPrompt", DecisionOptions.prompt(item));
        model.addAttribute("context", DecisionOptions.context(item));
        model.addAttribute("onBehalf", !assigned);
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
        request.setDecision(decision);
        request.setComment(comment);

        try {
            decisionService.recordDecision(scopeItemId, request, DecisionActor.from(principal));
            redirectAttributes.addFlashAttribute("message", "Decision recorded.");
        } catch (Exception e) {
            // Notify-first: if the source system rejected the decision or was unreachable,
            // nothing was recorded. Surface the error; the item stays pending so the
            // certifier can retry the send.
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/attest/" + scopeItemId;
        }

        return "redirect:/attest";
    }
}
