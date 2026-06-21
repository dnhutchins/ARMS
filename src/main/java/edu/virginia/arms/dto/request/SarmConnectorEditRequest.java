package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request body for editing a SARM source connector.
 * Allows changing name, base URL, bearer token, and status.
 */
@Data
public class SarmConnectorEditRequest {

    private java.util.UUID id;

    @NotBlank(message = "Connector name is required")
    private String name;

    @NotBlank(message = "Base URL is required")
    private String baseUrl;

    private String bearerToken;

    private String status = "ACTIVE";
}
