package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

/**
 * Request body for recording a decision on a ScopeItem.
 *
 * <p>There is deliberately no certifier, campaign or delegation field: ARMS takes those from
 * the authenticated caller and the item, so a caller cannot decide in someone else's name.</p>
 */
@Data
public class DecisionRequest {

    @NotBlank(message = "Decision value is required")
    private String decision;

    private String channel = "web";

    @Size(max = 2000)
    private String comment;

    /** Optional client-supplied key. Reuse it to retry a request whose response was lost. */
    private String idempotencyKey;

    /**
     * Scope item ID for web controller usage (REST API uses path variable).
     */
    private UUID scopeItemId;
}
