package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.*;

/**
 * Certifier identity source connector.
 * Provides the actual identity data for certifier users (LDAP, JDBC, REST, CUSTOM).
 * The SARM spec only defines a "certifier hint" — how that maps to an actual
 * certifier user is implementation-specific.
 */
@Entity
@Table(name = "arms_connector_certifier_source")
@DiscriminatorValue("CERTIFIER_SOURCE")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CertifierSourceConnector extends Connector {

    @Column(name = "sub_type", nullable = false, length = 30)
    private String subType; // LDAP, JDBC, REST, CUSTOM

    @Column(name = "connection_url", length = 1000)
    private String connectionUrl;

    @Column(name = "bind_dn", length = 500)
    private String bindDn;

    @Column(name = "user_search_base", length = 500)
    private String userSearchBase;

    @Column(name = "user_id_attribute", length = 50)
    @Builder.Default
    private String userIdAttribute = "eppn"; // eppn, sAMAccountName, uid

    /**
     * Non-LDAP credentials stored as JSONB.
     * For LDAP, use username/password fields on the base Connector if needed.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "credentials_json", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> credentialsJson = new HashMap<>();

    // Subtype-specific getters/setters
    public String getSubType() { return subType; }
    public void setSubType(String subType) { this.subType = subType; }

    public String getConnectionUrl() { return connectionUrl; }
    public void setConnectionUrl(String connectionUrl) { this.connectionUrl = connectionUrl; }

    public String getBindDn() { return bindDn; }
    public void setBindDn(String bindDn) { this.bindDn = bindDn; }

    public String getUserSearchBase() { return userSearchBase; }
    public void setUserSearchBase(String userSearchBase) { this.userSearchBase = userSearchBase; }

    public String getUserIdAttribute() { return userIdAttribute; }
    public void setUserIdAttribute(String userIdAttribute) { this.userIdAttribute = userIdAttribute; }

    @JsonIgnore
    public Map<String, Object> getCredentialsJson() { return credentialsJson; }
    public void setCredentialsJson(Map<String, Object> credentialsJson) { this.credentialsJson = credentialsJson; }

    @Override
    public String getConnectorType() {
        return "CERTIFIER_SOURCE";
    }

    public static CertifierSourceConnectorBuilder builder() {
        return new CertifierSourceConnectorBuilder();
    }

    public static class CertifierSourceConnectorBuilder {
        private String name;
        private Map<String, Object> credentials;
        private Map<String, Object> config;
        private Boolean active;
        private Connector.Status status;
        private String description;
        private String subType;
        private String connectionUrl;
        private String bindDn;
        private String userSearchBase;
        private String userIdAttribute;
        private Map<String, Object> credentialsJson;

        CertifierSourceConnectorBuilder() {
        }

        public CertifierSourceConnectorBuilder name(String name) { this.name = name; return this; }
        public CertifierSourceConnectorBuilder credentials(Map<String, Object> credentials) { this.credentials = credentials; return this; }
        public CertifierSourceConnectorBuilder config(Map<String, Object> config) { this.config = config; return this; }
        public CertifierSourceConnectorBuilder active(Boolean active) { this.active = active; return this; }
        public CertifierSourceConnectorBuilder status(Connector.Status status) { this.status = status; return this; }
        public CertifierSourceConnectorBuilder description(String description) { this.description = description; return this; }

        public CertifierSourceConnectorBuilder subType(String subType) { this.subType = subType; return this; }
        public CertifierSourceConnectorBuilder connectionUrl(String connectionUrl) { this.connectionUrl = connectionUrl; return this; }
        public CertifierSourceConnectorBuilder bindDn(String bindDn) { this.bindDn = bindDn; return this; }
        public CertifierSourceConnectorBuilder userSearchBase(String userSearchBase) { this.userSearchBase = userSearchBase; return this; }
        public CertifierSourceConnectorBuilder userIdAttribute(String userIdAttribute) { this.userIdAttribute = userIdAttribute; return this; }
        public CertifierSourceConnectorBuilder credentialsJson(Map<String, Object> credentialsJson) { this.credentialsJson = credentialsJson; return this; }

        public CertifierSourceConnector build() {
            CertifierSourceConnector connector = new CertifierSourceConnector();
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
            connector.setConnectionUrl(connectionUrl);
            connector.setBindDn(bindDn);
            connector.setUserSearchBase(userSearchBase);
            connector.setUserIdAttribute(userIdAttribute);
            connector.setCredentialsJson(credentialsJson != null ? credentialsJson : new HashMap<>());
            return connector;
        }
    }
}
