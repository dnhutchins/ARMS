package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;
import lombok.Data;

import java.util.UUID;

/**
 * Form DTO for recording a decision on a scope item.
 */
@Data
@Builder
public class DecisionForm {

    /**
     * The scope item ID to decide on.
     */
    @NotBlank(message = "Scope item is required")
    private UUID scopeItemId;

    /**
     * The decision: approve, revoke, remove, defer, abstain.
     */
    @NotBlank(message = "Decision is required")
    private String decision;

    /**
     * Optional comment explaining the decision.
     */
    private String comment;

    /**
     * The certifier's identifier (EPPN or similar).
     */
    private String certifierId;

    /**
     * Channel through which the decision was made: web, email, api.
     */
    @Builder.Default
    private String channel = "web";

    /**
     * Idempotency key to prevent duplicate decisions.
     */
    private String idempotencyKey;
}
