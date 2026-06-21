package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Minimal request for registering a SARM source connector with bearer-token auth.
 * The form collects name, base URL, bearer token, and status.
 * On submit, the app performs a SARM /capabilities handshake and presents
 * a confirmation page for the admin to review before saving.
 */
@Data
public class SarmConnectorHandshakeRequest {

    @NotBlank(message = "Connector name is required")
    private String name;

    @NotBlank(message = "Base URL is required")
    private String baseUrl;

    @NotBlank(message = "Bearer token is required")
    private String bearerToken;

    private String status = "ACTIVE";
}
