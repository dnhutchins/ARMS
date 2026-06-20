package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request DTO for creating/updating Certifier Source connectors.
 */
@Data
public class CertifierSourceConnectorCreateRequest {

    @NotBlank(message = "Name is required")
    private String name;

    private String description;

    @NotBlank(message = "SubType is required")
    private String subType;

    @NotBlank(message = "Connection URL is required")
    private String connectionUrl;

    private String bindDn;

    private String userSearchBase;

    private String userIdAttribute;

    /**
     * Credentials JSON submitted as a string from the web form textarea.
     * The service layer parses this into a Map for JPA storage.
     */
    private String credentialsJson;

    @NotNull(message = "Status is required")
    private String status;
}
