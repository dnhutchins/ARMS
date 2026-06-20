package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request DTO for creating/updating Auth Source connectors.
 */
@Data
public class AuthSourceConnectorCreateRequest {

    @NotBlank(message = "Name is required")
    private String name;

    private String description;

    @NotBlank(message = "SubType is required")
    private String subType;

    private String providerName;

    private String metadataUrl;

    private String metadataXml;

    private String discoveryUrl;

    private String clientId;

    private String clientSecretEncrypted;

    private String callbackUrl;

    private String issuer;

    private String scopes;

    @NotNull(message = "Status is required")
    private String status;
}
