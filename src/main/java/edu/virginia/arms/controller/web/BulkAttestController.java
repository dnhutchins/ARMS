package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.security.DecisionActor;
import edu.virginia.arms.service.CertifierIdentityService;
import edu.virginia.arms.service.DecisionOptions;
import edu.virginia.arms.service.DecisionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bulk attestation: one answer for several of the certifier's own items.
 *
 * <p>Items are grouped by the Source System's {@code resourceId} (§3.3) and by their declared
 * options, so whichever option is chosen is valid for every item in its group (§3.3.1).</p>
 */
@Slf4j
@Controller
@RequestMapping("/attest")
@RequiredArgsConstructor
public class BulkAttestController {

    private final ScopeItemRepository scopeItemRepository;
    private final CertifierIdentityService certifierIdentity;
    private final DecisionService decisionService;

    /** Items that can share one answer. */
    public record BulkGroup(String label, String campaignName, String prompt,
                            Map<String, String> options, List<ScopeItem> items) {
    }

    private record GroupKey(UUID campaignId, String resourceId, Map<String, String> options) {
    }

    @GetMapping("/bulk")
    public String showBulkForm(Model model, Authentication principal) {
        Map<GroupKey, BulkGroup> groups = new LinkedHashMap<>();
        String certifierId = certifierIdentity.identifierFor(principal.getName());
        for (ScopeItem item : scopeItemRepository.findPendingForCertifier(certifierId)) {
            Map<String, String> options = DecisionOptions.labels(item);
            GroupKey key = new GroupKey(item.getCampaign().getId(), item.getResourceId(), options);
            groups.computeIfAbsent(key, k -> new BulkGroup(
                    item.getResourceLabel() != null ? item.getResourceLabel() : "Other items",
                    item.getCampaign().getName(), DecisionOptions.prompt(item), options, new ArrayList<>()))
                    .items().add(item);
        }
        model.addAttribute("groups", List.copyOf(groups.values()));
        model.addAttribute("pageTitle", "Bulk Attestation");
        return "attest/bulk";
    }

    /**
     * Each item is its own transaction and its own Decision, so one refusal does not undo
     * the items the Source System has already accepted.
     */
    @PostMapping("/bulk")
    public String processBulkAttest(@RequestParam(required = false) List<UUID> itemIds,
                                    @RequestParam String decision,
                                    @RequestParam(required = false) String comment,
                                    RedirectAttributes redirectAttributes,
                                    Authentication principal) {
        if (itemIds == null || itemIds.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", "Select at least one item.");
            return "redirect:/attest/bulk";
        }

        DecisionActor actor = DecisionActor.from(principal);
        int recorded = 0;
        List<String> failures = new ArrayList<>();
        for (UUID id : itemIds) {
            DecisionRequest request = new DecisionRequest();
            request.setDecision(decision);
            request.setComment(comment);
            request.setChannel("bulk");
            try {
                decisionService.recordDecision(id, request, actor);
                recorded++;
            } catch (Exception e) {
                log.warn("Bulk decision on item {} was not recorded: {}", id, e.getMessage());
                String label = scopeItemRepository.findByIdAndDeletedAtIsNull(id)
                        .map(ScopeItem::getSubjectLabel).orElse("Item " + id);
                failures.add(label + ": " + e.getMessage());
            }
        }

        if (recorded > 0) {
            redirectAttributes.addFlashAttribute("message", "Recorded " + recorded
                    + (recorded == 1 ? " decision." : " decisions."));
        }
        if (!failures.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", failures.size()
                    + " not recorded and still pending. " + String.join(" | ", failures));
        }
        return "redirect:/attest/bulk";
    }
}
