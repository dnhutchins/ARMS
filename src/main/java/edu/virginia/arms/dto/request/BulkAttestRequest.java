package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/**
 * Form DTO for bulk attestation of scope items.
 */
@Data
public class BulkAttestRequest {

    /**
     * The campaign run ID.
     */
    @NotBlank(message = "Run ID is required")
    private UUID runId;

    /**
     * List of scope item IDs to attest.
     */
    @NotEmpty(message = "At least one scope item is required")
    private List<UUID> scopeItemIds;

    /**
     * The decision to apply to all items: approve, revoke, remove, defer, abstain.
     */
    @NotBlank(message = "Decision is required")
    private String decision;

    /**
     * Optional comment explaining the bulk decision.
     */
    private String comment;
}
