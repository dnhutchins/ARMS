package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Minimal request for creating a SARM source connector.
 * No credentials or config — the capabilities handshake (POST /connectors/{id}/handshake-confirm)
 * collects conformance level and signing info from the source system.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SarmSourceConnectorCreateRequest {

    @NotBlank(message = "Connector name is required")
    private String name;

    @NotBlank(message = "Base URL is required")
    private String baseUrl;

    private String description;
}
