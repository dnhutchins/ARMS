package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.InterceptCheckResponse;
import edu.virginia.arms.dto.response.SarmInterceptResponse;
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
     * SARM v0.3-compliant intercept check (§6). Returns a single aggregate action
     * verdict, reconciling items across the subject's internal campaigns to the
     * MOST RESTRICTIVE applicable action (§6.3). Never exposes campaign structure.
     * Fails open (returns "none") on any error (§6.4, §11.4).
     *
     * @param subject     the authenticating principal identifier (required)
     * @param audience    the SP/RP being authenticated to (optional; scopes relevance)
     * @param redirectBase absolute base URL for building the redirect target
     */
    @Transactional(readOnly = true)
    public SarmInterceptResponse checkInterceptVerdict(String subject, String audience, String redirectBase) {
        String cacheKey = CACHE_KEY_PREFIX + "verdict:" + subject + ":" + (audience != null ? audience : "none");
        try {
            SarmInterceptResponse cached = cacheService.get(cacheKey, SarmInterceptResponse.class);
            if (cached != null) {
                log.debug("Cache hit for SARM intercept verdict: {}", subject);
                return cached;
            }
        } catch (Exception e) {
            log.warn("Cache read failed for verdict, proceeding without cache: {}", e.getMessage());
        }

        try {
            SarmInterceptResponse verdict = computeVerdict(subject, audience, redirectBase);
            try {
                cacheService.put(cacheKey, verdict, CACHE_TTL_SECONDS);
            } catch (Exception e) {
                log.warn("Cache write failed for verdict: {}", e.getMessage());
            }
            return verdict;
        } catch (Exception e) {
            // MUST fail open (SARM §6.4, §11.4)
            log.error("SARM intercept verdict failed for subject {}: {}. Failing open.", subject, e.getMessage());
            return SarmInterceptResponse.none();
        }
    }

    private SarmInterceptResponse computeVerdict(String subject, String audience, String redirectBase) {
        List<ScopeItem> pendingItems = scopeItemRepository.findBySubjectIdAndActiveRun(subject);
        if (pendingItems.isEmpty()) {
            return SarmInterceptResponse.none();
        }

        // Reconcile across the subject's campaigns to the most restrictive action.
        // Rank: required (2) > optional (1) > none (0).
        int bestRank = 0;
        UUID redirectCampaignId = null;
        String message = null;
        boolean anyRelevant = false;

        Map<UUID, List<ScopeItem>> byCampaign = pendingItems.stream()
                .collect(Collectors.groupingBy(si -> si.getCampaign().getId()));

        for (var entry : byCampaign.entrySet()) {
            UUID campaignId = entry.getKey();
            Campaign campaign = campaignRepository.findById(campaignId).orElse(null);
            if (campaign == null || !Boolean.TRUE.equals(campaign.getActive())) continue;

            // Audience scoping: if the campaign declares relevant audiences and the
            // supplied audience is not among them, this campaign does not apply (§6.2).
            if (audience != null && campaign.getContextData() != null) {
                Object relevantAudiences = campaign.getContextData().get("audiences");
                if (relevantAudiences instanceof List<?> urls && !urls.isEmpty()
                        && urls.stream().noneMatch(u -> u.toString().equals(audience))) {
                    continue;
                }
            }

            anyRelevant = true;
            int rank = actionRank(interceptBehaviorFor(campaign));
            if (rank > bestRank) {
                bestRank = rank;
                redirectCampaignId = campaignId;
                message = campaign.getName() != null
                        ? "You have access reviews waiting for " + campaign.getName() + "."
                        : "You have access reviews waiting.";
            }
        }

        if (!anyRelevant || bestRank == 0) {
            return SarmInterceptResponse.none();
        }

        String action = bestRank == 2
                ? SarmInterceptResponse.ACTION_REDIRECT_REQUIRED
                : SarmInterceptResponse.ACTION_REDIRECT_OPTIONAL;

        // redirectUrl is load-bearing and REQUIRED for both redirect actions (§6.3).
        String base = redirectBase != null ? redirectBase.replaceAll("/+$", "") : "";
        String redirectUrl = base + "/attest/intercept/" + redirectCampaignId;

        return SarmInterceptResponse.builder()
                .action(action)
                .redirectUrl(redirectUrl)
                .message(message)
                .build();
    }

    /** Resolve the campaign's intercept behavior, defaulting to ADVISORY. */
    private InterceptBehavior interceptBehaviorFor(Campaign campaign) {
        if (campaign.getContextData() != null && campaign.getContextData().get("interceptBehavior") != null) {
            try {
                return InterceptBehavior.valueOf(campaign.getContextData().get("interceptBehavior").toString());
            } catch (IllegalArgumentException ignored) {
                // fall through to default
            }
        }
        return InterceptBehavior.ADVISORY;
    }

    /** Map an intercept behavior to a verdict rank (0=none, 1=optional, 2=required). */
    private int actionRank(InterceptBehavior behavior) {
        return switch (behavior) {
            case REQUIRE_COMPLETION -> 2;
            case ALLOW_DEFERRAL, ADVISORY -> 1;
        };
    }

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
                        si -> si.getCampaign().getId()));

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

            // Use campaign-level intercept behavior (campaign default)
            InterceptBehavior behavior = InterceptBehavior.ADVISORY;
            if (campaign.getContextData() != null && campaign.getContextData().get("interceptBehavior") != null) {
                try {
                    behavior = InterceptBehavior.valueOf(
                            campaign.getContextData().get("interceptBehavior").toString());
                } catch (IllegalArgumentException e) {
                    // Fall back to default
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
