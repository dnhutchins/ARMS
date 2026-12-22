package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.util.HashMap;
import java.util.Map;

/**
 * Authentication source connector.
 * Configures SAML or OIDC identity providers for user authentication flows.
 */
@Entity
@Table(name = "arms_connector_auth_source")
@DiscriminatorValue("AUTH_SOURCE")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuthSourceConnector extends Connector {

    @Column(name = "sub_type", nullable = false, length = 30)
    private String subType; // SAML, OIDC

    @Column(name = "provider_name", length = 255)
    private String providerName;

    @Column(name = "metadata_url", length = 1000)
    private String metadataUrl;

    /**
     * Inline SAML metadata XML (alternative to metadataUrl).
     */
    @Column(name = "metadata_xml")
    private String metadataXml;

    @Column(name = "discovery_url", length = 1000)
    private String discoveryUrl;

    @Column(name = "client_id", length = 255)
    private String clientId;

    /**
     * Encrypted OAuth2 client secret.
     */
    @Column(name = "client_secret_encrypted", length = 1000)
    private String clientSecretEncrypted;

    @Column(name = "callback_url", length = 1000)
    private String callbackUrl;

    @Column(name = "issuer", length = 255)
    private String issuer;

    @Column(name = "scopes", length = 500)
    private String scopes;

    // Subtype-specific getters/setters
    public String getSubType() { return subType; }
    public void setSubType(String subType) { this.subType = subType; }

    public String getProviderName() { return providerName; }
    public void setProviderName(String providerName) { this.providerName = providerName; }

    public String getMetadataUrl() { return metadataUrl; }
    public void setMetadataUrl(String metadataUrl) { this.metadataUrl = metadataUrl; }

    public String getMetadataXml() { return metadataXml; }
    public void setMetadataXml(String metadataXml) { this.metadataXml = metadataXml; }

    public String getDiscoveryUrl() { return discoveryUrl; }
    public void setDiscoveryUrl(String discoveryUrl) { this.discoveryUrl = discoveryUrl; }

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }

    @JsonIgnore
    public String getClientSecretEncrypted() { return clientSecretEncrypted; }
    public void setClientSecretEncrypted(String clientSecretEncrypted) { this.clientSecretEncrypted = clientSecretEncrypted; }

    public String getCallbackUrl() { return callbackUrl; }
    public void setCallbackUrl(String callbackUrl) { this.callbackUrl = callbackUrl; }

    public String getIssuer() { return issuer; }
    public void setIssuer(String issuer) { this.issuer = issuer; }

    public String getScopes() { return scopes; }
    public void setScopes(String scopes) { this.scopes = scopes; }

    @Override
    public String getConnectorType() {
        return "AUTH_SOURCE";
    }

    public static AuthSourceConnectorBuilder builder() {
        return new AuthSourceConnectorBuilder();
    }

    public static class AuthSourceConnectorBuilder {
        private String name;
        private Map<String, Object> credentials;
        private Map<String, Object> config;
        private Boolean active;
        private Connector.Status status;
        private String description;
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

        AuthSourceConnectorBuilder() {
        }

        public AuthSourceConnectorBuilder name(String name) { this.name = name; return this; }
        public AuthSourceConnectorBuilder credentials(Map<String, Object> credentials) { this.credentials = credentials; return this; }
        public AuthSourceConnectorBuilder config(Map<String, Object> config) { this.config = config; return this; }
        public AuthSourceConnectorBuilder active(Boolean active) { this.active = active; return this; }
        public AuthSourceConnectorBuilder status(Connector.Status status) { this.status = status; return this; }
        public AuthSourceConnectorBuilder description(String description) { this.description = description; return this; }

        public AuthSourceConnectorBuilder subType(String subType) { this.subType = subType; return this; }
        public AuthSourceConnectorBuilder providerName(String providerName) { this.providerName = providerName; return this; }
        public AuthSourceConnectorBuilder metadataUrl(String metadataUrl) { this.metadataUrl = metadataUrl; return this; }
        public AuthSourceConnectorBuilder metadataXml(String metadataXml) { this.metadataXml = metadataXml; return this; }
        public AuthSourceConnectorBuilder discoveryUrl(String discoveryUrl) { this.discoveryUrl = discoveryUrl; return this; }
        public AuthSourceConnectorBuilder clientId(String clientId) { this.clientId = clientId; return this; }
        public AuthSourceConnectorBuilder clientSecretEncrypted(String clientSecretEncrypted) { this.clientSecretEncrypted = clientSecretEncrypted; return this; }
        public AuthSourceConnectorBuilder callbackUrl(String callbackUrl) { this.callbackUrl = callbackUrl; return this; }
        public AuthSourceConnectorBuilder issuer(String issuer) { this.issuer = issuer; return this; }
        public AuthSourceConnectorBuilder scopes(String scopes) { this.scopes = scopes; return this; }

        public AuthSourceConnector build() {
            AuthSourceConnector connector = new AuthSourceConnector();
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
            connector.setSubType(subType);
            connector.setProviderName(providerName);
            connector.setMetadataUrl(metadataUrl);
            connector.setMetadataXml(metadataXml);
            connector.setDiscoveryUrl(discoveryUrl);
            connector.setClientId(clientId);
            connector.setClientSecretEncrypted(clientSecretEncrypted);
            connector.setCallbackUrl(callbackUrl);
            connector.setIssuer(issuer);
            connector.setScopes(scopes);
            return connector;
        }
    }
}
