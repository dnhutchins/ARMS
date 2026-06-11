package edu.virginia.arms.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Response for the Intercept Check API (SARM spec §6).
 * Performance target: p99 < 500ms. Must fail-open.
 */
@Data
@Builder
public class InterceptCheckResponse {
    private boolean hasPendingItems;
    private int itemCount;
    private List<CampaignInfo> campaigns;

    @Data
    @Builder
    public static class CampaignInfo {
        private UUID campaignId;
        private String campaignName;
        private int itemCount;
        private String behavior;
        private boolean audienceRelevant;
        private String redirectUrl;
    }

    /**
     * Empty response for fail-open behavior.
     */
    public static InterceptCheckResponse empty() {
        return InterceptCheckResponse.builder()
                .hasPendingItems(false)
                .itemCount(0)
                .campaigns(List.of())
                .build();
    }
}
