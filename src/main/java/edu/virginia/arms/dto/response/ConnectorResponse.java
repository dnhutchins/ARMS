package edu.virginia.arms.dto.response;

import lombok.Data;
import lombok.Builder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Unified response DTO for displaying all connector types in a single list view.
 * Normalizes the display across SARM source, email, certifier source, and auth source connectors.
 */
@Data
@Builder
public class ConnectorResponse {

    private UUID id;
    private String name;
    private String description;
    private String connectorType;    // SARM_SOURCE, EMAIL, CERTIFIER_SOURCE, AUTH_SOURCE
    private String displayType;      // Human-readable: "SARM Source", "Email (SMTP)", etc.
    private String status;
    private String detailField1;     // baseUrl / smtpHost / connectionUrl / metadataUrl
    private String detailField2;     // authMethod / fromAddress / userIdAttribute / providerName
    private String baseUrl;
    private String authMethod;
    private String conformanceLevel;
    private List<SarmScopeItem> scopeItems;
    private Boolean active;
    private String credentialsJson;
    private String configJson;
    private Instant createdAt;
}
