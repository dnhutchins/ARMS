package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.InterceptCheckResponse;
import edu.virginia.arms.dto.response.SarmInterceptResponse;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Intercept Check (§6): does the person logging in have attestations waiting <em>for them to
 * make</em>? The {@code subject} parameter is the authenticating principal, i.e. the
 * certifier. It is not a ScopeItem's subjectId, which names the person being reviewed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InterceptService {

    private static final String CACHE_KEY_PREFIX = "intercept:verdict:";
    private static final int CACHE_TTL_SECONDS = 60; // §6.4 upper bound
    private static final String MESSAGE = "You have access reviews waiting.";

    private final ScopeItemRepository scopeItemRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final CertifierIdentityService certifierIdentity;
    private final CacheService cacheService;

    /**
     * One aggregate verdict across the certifier's campaigns, taking the most restrictive.
     * Fails open on any error (§6.4, §11.4).
     */
    @Transactional(readOnly = true)
    public SarmInterceptResponse checkInterceptVerdict(String subject, String audience, String redirectBase) {
        String cacheKey = CACHE_KEY_PREFIX + subject + ":" + (audience != null ? audience : "none");
        try {
            SarmInterceptResponse cached = cacheService.get(cacheKey, SarmInterceptResponse.class);
            if (cached != null) {
                return cached;
            }
        } catch (Exception e) {
            log.debug("Intercept cache unavailable: {}", e.getMessage());
        }

        SarmInterceptResponse verdict;
        try {
            verdict = computeVerdict(subject, audience, redirectBase);
        } catch (Exception e) {
            log.error("Intercept check failed for {}; failing open: {}", subject, e.getMessage());
            return SarmInterceptResponse.none();
        }

        // Never cache redirect_required: someone who has just finished their reviews would be
        // sent back to an empty list on every login until the entry expired.
        if (!SarmInterceptResponse.ACTION_REDIRECT_REQUIRED.equals(verdict.getAction())) {
            cacheService.put(cacheKey, verdict, CACHE_TTL_SECONDS);
        }
        return verdict;
    }

    private SarmInterceptResponse computeVerdict(String subject, String audience, String redirectBase) {
        UUID redirectCampaignId = null;
        boolean required = false;

        for (Map.Entry<Campaign, List<ScopeItem>> entry : pendingByCampaign(subject).entrySet()) {
            Campaign campaign = entry.getKey();
            if (!appliesTo(campaign, audience)) {
                continue;
            }
            boolean campaignRequires = behaviorOf(campaign) == InterceptBehavior.REQUIRE_COMPLETION;
            if (redirectCampaignId == null || (campaignRequires && !required)) {
                redirectCampaignId = campaign.getId();
                required = campaignRequires;
            }
        }

        if (redirectCampaignId == null) {
            return SarmInterceptResponse.none();
        }
        String base = redirectBase != null ? redirectBase.replaceAll("/+$", "") : "";
        return SarmInterceptResponse.builder()
                .action(required ? SarmInterceptResponse.ACTION_REDIRECT_REQUIRED
                        : SarmInterceptResponse.ACTION_REDIRECT_OPTIONAL)
                .redirectUrl(base + "/attest/intercept/" + redirectCampaignId)
                .message(MESSAGE) // No campaign names or counts: the IdP must not see them (§6.3).
                .build();
    }

    /** Campaign detail for ARMS's own staff-only API. Never exposed to an IdP. */
    @Transactional(readOnly = true)
    public InterceptCheckResponse checkIntercept(String subject, String audience) {
        List<InterceptCheckResponse.CampaignInfo> campaigns = new ArrayList<>();
        int itemCount = 0;
        for (Map.Entry<Campaign, List<ScopeItem>> entry : pendingByCampaign(subject).entrySet()) {
            Campaign campaign = entry.getKey();
            itemCount += entry.getValue().size();
            campaigns.add(InterceptCheckResponse.CampaignInfo.builder()
                    .campaignId(campaign.getId())
                    .campaignName(campaign.getName())
                    .itemCount(entry.getValue().size())
                    .behavior(behaviorOf(campaign).name())
                    .audienceRelevant(appliesTo(campaign, audience))
                    .redirectUrl("/attest/intercept/" + campaign.getId())
                    .build());
        }
        return InterceptCheckResponse.builder()
                .hasPendingItems(!campaigns.isEmpty())
                .itemCount(itemCount)
                .campaigns(campaigns)
                .build();
    }

    private Map<Campaign, List<ScopeItem>> pendingByCampaign(String subject) {
        Map<UUID, Campaign> campaigns = new LinkedHashMap<>();
        Map<UUID, List<ScopeItem>> items = new LinkedHashMap<>();
        for (ScopeItem item : scopeItemRepository.findPendingForCertifier(certifierIdentity.identifierFor(subject))) {
            UUID id = item.getCampaign().getId();
            campaigns.putIfAbsent(id, item.getCampaign());
            items.computeIfAbsent(id, k -> new ArrayList<>()).add(item);
        }
        Map<Campaign, List<ScopeItem>> result = new LinkedHashMap<>();
        campaigns.forEach((id, campaign) -> result.put(campaign, items.get(id)));
        return result;
    }

    /** A campaign that lists audiences applies only to those; otherwise it applies to all (§6.2). */
    private boolean appliesTo(Campaign campaign, String audience) {
        if (audience == null || campaign.getContextData() == null) {
            return true;
        }
        Object audiences = campaign.getContextData().get("audiences");
        return !(audiences instanceof List<?> list) || list.isEmpty()
                || list.stream().anyMatch(a -> audience.equals(String.valueOf(a)));
    }

    /** Intercept behavior has been configured per run since migration V8. */
    private InterceptBehavior behaviorOf(Campaign campaign) {
        return campaignRunRepository
                .findFirstByCampaignIdAndStateAndDeletedAtIsNullOrderByStartedAtDesc(campaign.getId(), "active")
                .map(CampaignRun::getInterceptBehavior)
                .orElse(InterceptBehavior.ADVISORY);
    }
}
