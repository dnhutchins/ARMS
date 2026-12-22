package edu.virginia.arms.controller.web;

import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.service.CertifierIdentityService;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;
import java.util.UUID;

/**
 * Intercept-based Thymeleaf controller.
 * Used when an IdP redirects a user to complete pending attestations.
 */
@Controller("webInterceptController")
@RequestMapping("/attest/intercept")
@RequiredArgsConstructor
public class InterceptController {

    private final CampaignRepository campaignRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final CertifierIdentityService certifierIdentity;

    /**
     * Intercept decision screen shown after IdP redirect.
     * GET /attest/intercept/{campaignId}
     */
    @GetMapping("/{campaignId}")
    public String interceptScreen(
            @PathVariable UUID campaignId,
            Model model,
            Authentication principal) {

        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        // Find pending items for this user in this campaign
        String eppn = principal.getName();
        List<ScopeItem> pendingItems = scopeItemRepository
                .findPendingForCertifier(certifierIdentity.identifierFor(eppn)).stream()
                .filter(item -> item.getCampaign().getId().equals(campaignId))
                .toList();

        model.addAttribute("campaign", campaign);
        model.addAttribute("pendingItems", pendingItems);
        model.addAttribute("eppn", eppn);
        model.addAttribute("pageTitle", "Pending Attestations - " + campaign.getName());
        return "intercept/list";
    }
}
