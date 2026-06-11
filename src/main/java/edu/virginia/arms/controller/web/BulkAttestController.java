package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.BulkAttestRequest;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.CampaignRunState;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.security.ArmAuthenticationToken;
import edu.virginia.arms.service.DecisionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

/**
 * Bulk attestation controller.
 * Allows a certifier to record decisions for multiple scope items at once.
 */
@Controller
@RequestMapping("/attest")
@RequiredArgsConstructor
public class BulkAttestController {

    private final CampaignRunRepository campaignRunRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final DecisionService decisionService;

    /**
     * Show bulk attestation form.
     * GET /attest/bulk
     */
    @GetMapping("/bulk")
    public String showBulkForm(Model model, ArmAuthenticationToken principal) {
        String eppn = principal.getEppn();

        // Get all active runs with pending items for this user
        List<CampaignRun> runs = campaignRunRepository.findByStateAndDeletedAtIsNull(
                CampaignRunState.ACTIVE.name(), Pageable.unpaged()).getContent();

        model.addAttribute("bulkRequest", new BulkAttestRequest());
        model.addAttribute("runs", runs);
        model.addAttribute("pendingItems", scopeItemRepository.findPendingForUser(eppn));
        return "attest/bulk";
    }

    /**
     * Process bulk attestation.
     * POST /attest/bulk
     */
    @PostMapping("/bulk")
    public String processBulkAttest(@RequestParam List<String> itemIds,
                                    @RequestParam String decision,
                                    @RequestParam(required = false) String comment,
                                    RedirectAttributes redirectAttributes,
                                    ArmAuthenticationToken principal) {
        int successCount = 0;
        for (String idStr : itemIds) {
            try {
                UUID id = UUID.fromString(idStr);
                DecisionRequest request = new DecisionRequest();
                request.setDecision(decision);
                request.setCertifierId(principal.getEppn());
                request.setChannel("web");
                request.setComment(comment);
                request.setIdempotencyKey(UUID.randomUUID().toString());
                decisionService.recordDecision(id, request);
                successCount++;
            } catch (Exception e) {
                // Continue processing other items
            }
        }
        redirectAttributes.addFlashAttribute("success",
                String.format("Recorded %d decisions.", successCount));
        return "redirect:/attest";
    }
}
