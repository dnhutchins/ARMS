package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

/**
 * Request body for creating a Connector.
 */
@Data
public class ConnectorCreateRequest {

    @NotBlank(message = "Connector name is required")
    private String name;

    @NotBlank(message = "Connector type is required")
    private String type;

    @NotBlank(message = "Base URL is required")
    private String baseUrl;

    private String authMethod = "bearer";

    private Map<String, Object> credentials;

    private Map<String, Object> config;

    private String description;

    private String status = "ACTIVE";
}
