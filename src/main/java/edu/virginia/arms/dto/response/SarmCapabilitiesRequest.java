package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * SARM Capability Exchange request from Attestation Engine to Source System.
 * Per SARM spec §4.7 — the AE declares its capabilities; the SS responds with its own.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SarmCapabilitiesRequest {

    @JsonProperty("schemas")
    private List<String> schemas;

    @JsonProperty("role")
    private String role;

    /**
     * Where the SS may deliver events (omitted for minimal handshake).
     */
    @JsonProperty("returnChannel")
    private Map<String, Object> returnChannel;

    @JsonProperty("signing")
    private SarmSigningConfig signing;

    /**
     * Static factory for the minimal AE capabilities request.
     */
    public static SarmCapabilitiesRequest aeMinimal() {
        return SarmCapabilitiesRequest.builder()
                .schemas(List.of("urn:ietf:params:sarm:api:messages:1.0:Capabilities"))
                .role("attestationEngine")
                .signing(SarmSigningConfig.builder()
                        .signs(false)
                        .requiresPeerSignatures(false)
                        .algorithms(List.of())
                        .build())
                .build();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SarmSigningConfig {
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
