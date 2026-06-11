package edu.virginia.arms.controller.web;

import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ConnectorRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.time.Instant;
import java.util.List;

/**
 * Dashboard controller showing high-level ARMS metrics.
 * GET /dashboard
 */
@Controller
@RequestMapping("/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final CampaignRepository campaignRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final ScopeItemRepository scopeItemRepository;
    private final ConnectorRepository connectorRepository;

    /**
     * Dashboard overview page.
     * GET /dashboard
     */
    @GetMapping
    @Transactional
    public String dashboard(Model model) {
        long activeCampaigns = campaignRepository.countByActiveTrueAndDeletedAtIsNull();
        long pendingDecisions = scopeItemRepository.countPendingForAttestation();
        long overdueItems = scopeItemRepository.countOverdueItems(Instant.now());
        long connectorCount = connectorRepository.countByActiveTrueAndDeletedAtIsNull();

        List<CampaignRun> activeRuns = campaignRunRepository.findByStateAndDeletedAtIsNull("active", Pageable.unpaged()).getContent();

        model.addAttribute("activeCampaigns", activeCampaigns);
        model.addAttribute("pendingDecisions", pendingDecisions);
        model.addAttribute("overdueItems", overdueItems);
        model.addAttribute("connectorCount", connectorCount);
        model.addAttribute("runs", activeRuns);
        model.addAttribute("pageTitle", "Dashboard");
        return "dashboard";
    }
}
