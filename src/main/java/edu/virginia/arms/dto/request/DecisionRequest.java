package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

/**
 * Request body for recording a decision on a ScopeItem.
 */
@Data
public class DecisionRequest {

    @NotBlank(message = "Decision value is required")
    private String decision;

    @NotBlank(message = "Certifier ID is required")
    private String certifierId;

    private String channel = "web";

    @Size(max = 2000)
    private String comment;

    private String campaignId;

    private String delegatedFrom;

    private String idempotencyKey;

    /**
     * Scope item ID for web controller usage (REST API uses path variable).
     */
    private UUID scopeItemId;
}
