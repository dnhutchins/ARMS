package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.*;

/**
 * SARM spec Source System connector.
 * Provides scope items via the Scope Discovery API and receives
 * decision notifications and remediation dispatches.
 */
@Entity
@Table(name = "arms_connector_sarm_source")
@DiscriminatorValue("SARM_SOURCE")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SarmSourceConnector extends Connector {

    @Column(name = "base_url", nullable = false, length = 1000)
    private String baseUrl;

    @Column(name = "auth_method", length = 30)
    @Builder.Default
    private String authMethod = "bearer";

    /**
     * Bearer token for simple bearer-token auth. Replaces the old credentials JSON
     * for the common case. Stored as plain TEXT (encrypted at rest via DB-level encryption
     * or disk encryption in production).
     */
    @Column(name = "bearer_token")
    private String bearerToken;

    /**
     * If authMethod is API_KEY: the encrypted API key value.
     */
    @Column(name = "api_key_encrypted", length = 1000)
    private String apiKeyEncrypted;

    @Column(name = "client_id", length = 255)
    private String clientId;

    /**
     * If authMethod is OAuth2/CLIENT_SECRET: the encrypted client secret.
     */
    @Column(name = "client_secret_encrypted", length = 1000)
    private String clientSecretEncrypted;

    /**
     * SARM conformance level: 1 (basic), 2 (full), or 3 (push). Default 1.
     * Updated during handshake to reflect the source system's capabilities.
     */
    @Column(name = "conformance_level")
    @Builder.Default
    private Integer conformanceLevel = 1;

    /**
     * SHA-256 thumbprint of the source system's signing certificate.
     * Received during handshake (capabilities exchange).
     */
    @Column(name = "signing_certificate_thumbprint", length = 64)
    private String signingCertificateThumbprint;

    /**
     * List of accepted SARM events (e.g., SCOPE_ITEM_CREATED, SCOPE_ITEM_UPDATED).
     * Received during handshake and confirmed by the admin.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "accepted_events", columnDefinition = "jsonb")
    @Builder.Default
    private List<String> acceptedEvents = new ArrayList<>();

    /**
     * Stores the SARM capabilities response during the handshake-to-confirm flow.
     * Persisted as JSONB so it survives entity reload between handshake and confirm.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "pending_handshake_response", columnDefinition = "jsonb")
    private Map<String, Object> pendingHandshakeResponse;

    /** SHA-256 of the token this source presents on the event return channel (§4.7). */
    @Column(name = "event_token_hash", length = 64)
    private String eventTokenHash;

    // lastSyncStatus / lastSyncAt inherited from Connector

    /**
     * Returns a builder that includes both parent (Connector) and child fields.
     * Lombok's @Builder on a subclass doesn't include parent class fields,
     * so we wrap the generated builder here.
     */
    // Subtype-specific getters/setters (parent class getters via @Getter on Connector)
    @JsonIgnore
    public String getEventTokenHash() { return eventTokenHash; }
    public void setEventTokenHash(String eventTokenHash) { this.eventTokenHash = eventTokenHash; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getAuthMethod() { return authMethod; }
    public void setAuthMethod(String authMethod) { this.authMethod = authMethod; }

    @JsonIgnore
    public String getBearerToken() { return bearerToken; }
    public void setBearerToken(String bearerToken) { this.bearerToken = bearerToken; }

    @JsonIgnore
    public String getApiKeyEncrypted() { return apiKeyEncrypted; }
    public void setApiKeyEncrypted(String apiKeyEncrypted) { this.apiKeyEncrypted = apiKeyEncrypted; }

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }

    @JsonIgnore
    public String getClientSecretEncrypted() { return clientSecretEncrypted; }
    public void setClientSecretEncrypted(String clientSecretEncrypted) { this.clientSecretEncrypted = clientSecretEncrypted; }

    public Integer getConformanceLevel() { return conformanceLevel; }
    public void setConformanceLevel(Integer conformanceLevel) { this.conformanceLevel = conformanceLevel; }

    public String getSigningCertificateThumbprint() { return signingCertificateThumbprint; }
    public void setSigningCertificateThumbprint(String signingCertificateThumbprint) { this.signingCertificateThumbprint = signingCertificateThumbprint; }

    public List<String> getAcceptedEvents() { return acceptedEvents; }
    public void setAcceptedEvents(List<String> acceptedEvents) { this.acceptedEvents = acceptedEvents; }

    public Map<String, Object> getPendingHandshakeResponse() { return pendingHandshakeResponse; }
    public void setPendingHandshakeResponse(Map<String, Object> pendingHandshakeResponse) {
        this.pendingHandshakeResponse = pendingHandshakeResponse;
    }

    // lastSyncStatus / lastSyncAt inherited from Connector via @Getter/@Setter

    @Override
    public String getConnectorType() {
        return "SARM_SOURCE";
    }

    public static SarmSourceConnectorBuilder builder() {
        return new SarmSourceConnectorBuilder();
    }

    /**
     * Custom builder that exposes both parent (Connector) and child fields.
     * Lombok's @Builder on a subclass only generates fields for the subclass,
     * so we manually handle all fields here without a delegate.
     */
    public static class SarmSourceConnectorBuilder {
        private String name;
        private Map<String, Object> credentials;
        private Map<String, Object> config;
        private Boolean active;
        private Connector.Status status;
        private String description;
        private String baseUrl;
        private String authMethod;
        private String bearerToken;
        private String apiKeyEncrypted;
        private String clientId;
        private String clientSecretEncrypted;
        private Integer conformanceLevel;
        private String signingCertificateThumbprint;
        private List<String> acceptedEvents;
        private Map<String, Object> pendingHandshakeResponse;

        SarmSourceConnectorBuilder() {
        }

        public SarmSourceConnectorBuilder name(String name) {
            this.name = name;
            return this;
        }

        public SarmSourceConnectorBuilder credentials(Map<String, Object> credentials) {
            this.credentials = credentials;
            return this;
        }

        public SarmSourceConnectorBuilder config(Map<String, Object> config) {
            this.config = config;
            return this;
        }

        public SarmSourceConnectorBuilder active(Boolean active) {
            this.active = active;
            return this;
        }

        public SarmSourceConnectorBuilder status(Connector.Status status) {
            this.status = status;
            return this;
        }

        public SarmSourceConnectorBuilder description(String description) {
            this.description = description;
            return this;
        }

        public SarmSourceConnectorBuilder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        public SarmSourceConnectorBuilder authMethod(String authMethod) {
            this.authMethod = authMethod;
            return this;
        }

        public SarmSourceConnectorBuilder bearerToken(String bearerToken) {
            this.bearerToken = bearerToken;
            return this;
        }

        public SarmSourceConnectorBuilder apiKeyEncrypted(String apiKeyEncrypted) {
            this.apiKeyEncrypted = apiKeyEncrypted;
            return this;
        }

        public SarmSourceConnectorBuilder clientId(String clientId) {
            this.clientId = clientId;
            return this;
        }

        public SarmSourceConnectorBuilder clientSecretEncrypted(String clientSecretEncrypted) {
            this.clientSecretEncrypted = clientSecretEncrypted;
            return this;
        }

        public SarmSourceConnectorBuilder conformanceLevel(Integer conformanceLevel) {
            this.conformanceLevel = conformanceLevel;
            return this;
        }

        public SarmSourceConnectorBuilder signingCertificateThumbprint(String signingCertificateThumbprint) {
            this.signingCertificateThumbprint = signingCertificateThumbprint;
            return this;
        }

        public SarmSourceConnectorBuilder acceptedEvents(List<String> acceptedEvents) {
            this.acceptedEvents = acceptedEvents;
            return this;
        }

        public SarmSourceConnectorBuilder pendingHandshakeResponse(Map<String, Object> pendingHandshakeResponse) {
            this.pendingHandshakeResponse = pendingHandshakeResponse;
            return this;
        }

        public SarmSourceConnector build() {
            SarmSourceConnector connector = new SarmSourceConnector();
            connector.setId(null);
            connector.setCreatedAt(null);
            connector.setUpdatedAt(null);
            connector.setDeletedAt(null);
            connector.setName(name);
            connector.setCredentials(credentials != null ? credentials : new HashMap<>());
            connector.setConfig(config != null ? config : new HashMap<>());
            connector.setActive(active != null ? active : true);
            connector.setStatus(status != null ? status : Connector.Status.ACTIVE);
            connector.setDescription(description);
            connector.setBaseUrl(baseUrl);
            connector.setAuthMethod(authMethod);
            connector.setBearerToken(bearerToken);
            connector.setApiKeyEncrypted(apiKeyEncrypted);
            connector.setClientId(clientId);
            connector.setClientSecretEncrypted(clientSecretEncrypted);
            connector.setConformanceLevel(conformanceLevel);
            connector.setSigningCertificateThumbprint(signingCertificateThumbprint);
            connector.setAcceptedEvents(acceptedEvents != null ? acceptedEvents : new ArrayList<>());
            connector.setPendingHandshakeResponse(pendingHandshakeResponse);
            return connector;
        }
    }
}
