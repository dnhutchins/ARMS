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

    // How the provider's assertions map onto ARMS users. See SsoSettings.
    private String usernameAttribute;
    private String emailAttribute;
    private String displayNameAttribute;
    private String rolesAttribute;
    /** One "provider value = ARMS_ROLE" per line. */
    private String roleMapping;
    private java.util.List<String> defaultRoles = new java.util.ArrayList<>(java.util.List.of("CERTIFIER"));
    private Boolean autoProvision = true;
    private String sarmIdentifierAttribute;
    private String sarmIdentifierTemplate;
}
