package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * SARM Capability Exchange response from Source System.
 * Per SARM spec §4.7 — the SS declares its conformance level, async support,
 * event vocabulary, and signing configuration.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SarmCapabilitiesResponse {

    @JsonProperty("schemas")
    private List<String> schemas;

    @JsonProperty("role")
    private String role;

    @JsonProperty("conformanceLevel")
    private Integer conformanceLevel;

    @JsonProperty("supportsAsync")
    private Boolean supportsAsync;

    @JsonProperty("supportsConditionalGet")
    private Boolean supportsConditionalGet;

    @JsonProperty("events")
    private List<String> events;

    @JsonProperty("signing")
    private SarmSigningInfo signing;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SarmSigningInfo {
        @JsonProperty("signs")
        private Boolean signs;

        @JsonProperty("requiresPeerSignatures")
        private Boolean requiresPeerSignatures;

        @JsonProperty("algorithms")
        private List<String> algorithms;

        @JsonProperty("key")
        private Map<String, Object> key;
    }
}
