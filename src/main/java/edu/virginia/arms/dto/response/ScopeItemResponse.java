package edu.virginia.arms.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API response for a ScopeItem resource.
 * Follows SARM spec §3.3 conventions.
 */
@Data
@Builder
public class ScopeItemResponse {
    private String id;
    private Meta meta;
    private String subjectType;
    private String subjectId;
    private String subjectLabel;
    private String resourceId;
    private String resourceLabel;
    private String certifierHint;
    private String assignedCertifierId;
    private String status;
    private List<String> decisionOptions;
    private Map<String, Object> contextData;
    private Instant dueDate;
    private Integer reminderCount;
    private Integer deferralCount;
    private DecisionResponse decision;
    private UUID campaignRunId;

    @Data
    @Builder
    public static class Meta {
        @Builder.Default
        private String resourceType = "ScopeItem";
        private Instant created;
        private Instant lastModified;
        private String version;
        private String location;
    }
}
