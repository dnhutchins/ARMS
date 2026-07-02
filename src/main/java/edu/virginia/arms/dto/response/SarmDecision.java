package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * SARM v0.3 Decision resource in wire format (§3.4).
 *
 * This is what the Attestation Engine POSTs to a Source System's
 * {@code POST /sarm/v1/Decisions} endpoint (§5). It deliberately carries only
 * the facts of the decision — it MUST NOT include a campaign reference; the
 * campaign that produced the decision is internal to the AE (§1.4, §3.4).
 *
 * The "decision" value MUST exactly match one of the "value" entries in the
 * referenced ScopeItem's decisionOptions (§3.3.1); the Source System rejects
 * an undeclared value with HTTP 400 (§5.5).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SarmDecision {

    public static final String SCHEMA = "urn:ietf:params:sarm:schemas:core:1.0:Decision";

    @JsonProperty("schemas")
    private List<String> schemas;

    /** Stable identifier for this Decision; also the idempotency key (§5.4). */
    @JsonProperty("id")
    private String id;

    @JsonProperty("meta")
    private Map<String, Object> meta;

    // ---- Required fields (§3.4) ----

    @JsonProperty("scopeItemId")
    private String scopeItemId;

    @JsonProperty("decision")
    private String decision;

    @JsonProperty("certifierId")
    private String certifierId;

    /** RFC3339 timestamp. */
    @JsonProperty("decidedAt")
    private String decidedAt;

    // ---- Optional fields (§3.4) ----

    @JsonProperty("channel")
    private String channel;

    @JsonProperty("comment")
    private String comment;

    @JsonProperty("delegatedFrom")
    private String delegatedFrom;
}
