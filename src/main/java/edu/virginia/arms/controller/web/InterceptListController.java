package edu.virginia.arms.controller.web;

import edu.virginia.arms.service.CertifierIdentityService;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Intercept list page — shows all pending items across active campaigns.
 * Linked from the sidebar as "Intercept".
 */
@Controller
@RequestMapping("/intercept")
@RequiredArgsConstructor
public class InterceptListController {

    private final ScopeItemRepository scopeItemRepository;
    private final CertifierIdentityService certifierIdentity;

    /**
     * List all pending intercept items across active campaigns.
     * Groups items by campaign for display.
     * GET /intercept/list
     */
    @GetMapping("/list")
    public String listAll(
            @RequestParam(required = false) String status,
            Model model,
            Authentication principal) {

        String eppn = principal.getName();
        List<ScopeItem> allPending = scopeItemRepository.findPendingForCertifier(certifierIdentity.identifierFor(eppn));

        // Filter by status if provided
        if (status != null && !status.isEmpty()) {
            allPending = allPending.stream()
                    .filter(item -> status.equals(item.getStatus()))
                    .toList();
        }

        // Group by campaign, preserving insertion order
        Map<UUID, List<ScopeItem>> groupedByCampaign = new LinkedHashMap<>();
        for (ScopeItem item : allPending) {
            UUID campaignId = item.getCampaign().getId();
            groupedByCampaign.computeIfAbsent(campaignId, k -> new java.util.ArrayList<>()).add(item);
        }

        model.addAttribute("groupedByCampaign", groupedByCampaign);
        model.addAttribute("allPendingItems", allPending);
        model.addAttribute("eppn", eppn);
        model.addAttribute("statusFilter", status);
        model.addAttribute("pageTitle", "Intercept — Pending Attestations");

        return "intercept/list-all";
    }
}
