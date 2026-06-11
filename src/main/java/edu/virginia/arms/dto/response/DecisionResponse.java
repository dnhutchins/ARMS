package edu.virginia.arms.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

/**
 * API response for a Decision resource.
 * Follows SARM spec §3.4 conventions.
 */
@Data
@Builder
public class DecisionResponse {
    private String id;
    private Meta meta;
    private UUID scopeItemId;
    private String decision;
    private String certifierId;
    private Instant decidedAt;
    private String channel;
    private String comment;
    private String campaignId;
    private String delegatedFrom;

    @Data
    @Builder
    public static class Meta {
        @Builder.Default
        private String resourceType = "Decision";
        private Instant created;
        private Instant lastModified;
        private String version;
        private String location;
    }
}
