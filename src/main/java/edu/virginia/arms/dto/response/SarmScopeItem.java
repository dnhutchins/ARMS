package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * SARM ScopeItem resource as returned by the Source System.
 * Per SARM spec §3.3 — one atomic attestation task.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SarmScopeItem {

    @JsonProperty("schemas")
    private List<String> schemas;

    /**
     * Unique identifier for this ScopeItem within the Source System. Opaque.
     */
    @JsonProperty("id")
    private String id;

    @JsonProperty("meta")
    private SarmMeta meta;

    /**
     * Identifier of the subject. Opaque.
     */
    @JsonProperty("subjectId")
    private String subjectId;

    /**
     * Human-readable label for the subject.
     */
    @JsonProperty("subjectLabel")
    private String subjectLabel;

    /**
     * Suggested certifier (external ID). Opaque.
     */
    @JsonProperty("certifierHint")
    private String certifierHint;

    /**
     * Ordered, non-empty list of decisions the SS will accept.
     */
    @JsonProperty("decisionOptions")
    private List<SarmDecisionOption> decisionOptions;

    /**
     * Opaque grouping key. ScopeItems sharing a resourceId may be presented together.
     */
    @JsonProperty("resourceId")
    private String resourceId;

    /**
     * Human-readable label for the grouping.
     */
    @JsonProperty("resourceLabel")
    private String resourceLabel;

    /**
     * Source-System-defined prompt to present alongside decision options.
     */
    @JsonProperty("decisionPrompt")
    private String decisionPrompt;

    /**
     * Additional metadata for display to the certifier.
     */
    @JsonProperty("contextData")
    private Map<String, Object> contextData;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SarmMeta {
        @JsonProperty("resourceType")
        private String resourceType;

        @JsonProperty("created")
        private String created;

        @JsonProperty("lastModified")
        private String lastModified;

        @JsonProperty("version")
        private String version;

        @JsonProperty("location")
        private String location;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SarmDecisionOption {
        @JsonProperty("value")
        private String value;

        @JsonProperty("label")
        private String label;
    }
}
