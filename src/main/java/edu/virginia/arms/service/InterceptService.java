package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.InterceptCheckResponse;
import edu.virginia.arms.entity.*;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for the Intercept Check API (SARM spec §6).
 * Performance target: p99 < 500ms. Must fail-open.
 * Uses Redis cache to meet latency requirements.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InterceptService {

    private final ScopeItemRepository scopeItemRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final CampaignRepository campaignRepository;
    private final CacheService cacheService;

    private static final String CACHE_KEY_PREFIX = "intercept:";
    private static final int CACHE_TTL_SECONDS = 60; // SARM spec §6.4 recommends up to 60s TTL

    /**
     * Checks if a user has pending attestations (SARM spec §6).
     * Caches results for up to 60 seconds. Fails open on error.
     */
    @Transactional(readOnly = true)
    public InterceptCheckResponse checkIntercept(String subject, String audience) {
        // Try cache first (SARM §6.4: caching with TTL up to 60s recommended)
        String cacheKey = CACHE_KEY_PREFIX + subject + ":" + (audience != null ? audience : "none");
        try {
            CachedIntercept cached = cacheService.get(cacheKey, CachedIntercept.class);
            if (cached != null) {
                log.debug("Cache hit for intercept check: {}", subject);
                return cached.toResponse();
            }
        } catch (Exception e) {
            log.warn("Cache read failed, proceeding without cache: {}", e.getMessage());
        }

        try {
            InterceptCheckResponse response = doCheckIntercept(subject, audience);
            cacheService.put(cacheKey, new CachedIntercept(response.isHasPendingItems(), response.getItemCount(), response.getCampaigns()), CACHE_TTL_SECONDS);
            return response;
        } catch (Exception e) {
            // MUST fail open (SARM §11.4)
            log.error("Intercept check failed for subject {}: {}. Failing open.", subject, e.getMessage());
            return InterceptCheckResponse.empty();
        }
    }

    private InterceptCheckResponse doCheckIntercept(String subject, String audience) {
        // Find pending scope items for this subject (eppn)
        List<ScopeItem> pendingItems = scopeItemRepository.findBySubjectIdAndActiveRun(subject);

        if (pendingItems.isEmpty()) {
            return InterceptCheckResponse.empty();
        }

        // Group by campaign
        Map<UUID, List<ScopeItem>> byCampaign = pendingItems.stream()
                .collect(Collectors.groupingBy(
                        si -> si.getCampaignRun().getCampaign().getId()));

        List<InterceptCheckResponse.CampaignInfo> campaignInfos = new ArrayList<>();

        for (var entry : byCampaign.entrySet()) {
            UUID campaignId = entry.getKey();
            List<ScopeItem> items = entry.getValue();

            Campaign campaign = campaignRepository.findById(campaignId).orElse(null);
            if (campaign == null || !Boolean.TRUE.equals(campaign.getActive())) continue;

            // Check audience relevance if specified
            boolean audienceRelevant = true;
            if (audience != null && campaign.getContextData() != null) {
                Object relevantAudiences = campaign.getContextData().get("audiences");
                if (relevantAudiences instanceof List<?> urls) {
                    audienceRelevant = urls.stream()
                            .anyMatch(u -> u.toString().equals(audience));
                }
            }

            // Use the most recent active run's intercept behavior, fall back to campaign default
            InterceptBehavior behavior = InterceptBehavior.ADVISORY;
            for (ScopeItem si : items) {
                if (si.getCampaignRun() != null && si.getCampaignRun().getInterceptBehavior() != null) {
                    behavior = si.getCampaignRun().getInterceptBehavior();
                    break;
                }
            }

            campaignInfos.add(InterceptCheckResponse.CampaignInfo.builder()
                    .campaignId(campaignId)
                    .campaignName(campaign.getName())
                    .itemCount(items.size())
                    .behavior(behavior != null ? behavior.name() : null)
                    .audienceRelevant(audienceRelevant)
                    .redirectUrl("/attest/intercept/" + campaignId)
                    .build());
        }

        return InterceptCheckResponse.builder()
                .hasPendingItems(!campaignInfos.isEmpty())
                .itemCount(pendingItems.size())
                .campaigns(campaignInfos)
                .build();
    }

    /**
     * Cached intercept check result.
     */
    public record CachedIntercept(
            boolean hasPendingItems,
            int itemCount,
            List<InterceptCheckResponse.CampaignInfo> campaigns
    ) {
        public InterceptCheckResponse toResponse() {
            return InterceptCheckResponse.builder()
                    .hasPendingItems(hasPendingItems)
                    .itemCount(itemCount)
                    .campaigns(campaigns)
                    .build();
        }
    }
}
