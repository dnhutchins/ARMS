package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Abstract base for all connector configurations.
 * Subtypes represent different connector purposes:
 * - EmailConnector: SMTP relay for sending emails
 * - SarmSourceConnector: SARM spec source systems (scope discovery, decisions, remediation)
 * - CertifierSourceConnector: identity sources for certifier users (LDAP, JDBC, REST)
 * - AuthSourceConnector: SAML/OIDC identity providers for user authentication
 */
@Entity
@Table(name = "arms_connectors")
@Inheritance(strategy = InheritanceType.JOINED)
@DiscriminatorColumn(name = "connector_type", discriminatorType = DiscriminatorType.STRING, length = 30)
@DiscriminatorValue("BASE")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
public abstract class Connector extends BaseEntity {

    @Column(name = "name", nullable = false, length = 100, unique = true)
    private String name;

    /**
     * Connector-specific configuration (JSONB).
     * Used by subtypes for arbitrary key-value configuration.
     */
    /**
     * Connector credentials (JSONB key-value store).
     * Subtypes use this for API keys, tokens, and other secrets.
     */
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "credentials", columnDefinition = "jsonb")
    private Map<String, Object> credentials;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    private Map<String, Object> config;

    @Column(name = "is_active", nullable = false)
    private Boolean active;

    /**
     * Connector operational status.
     * ACTIVE = operational, INACTIVE = disabled, ERROR = health check failed
     */
    @Enumerated(EnumType.STRING) // Without this Hibernate stored ordinals ("0") in this VARCHAR
    @Column(name = "status", nullable = false, length = 20)
    private Status status;

    @Column(name = "last_sync_status")
    private String lastSyncStatus;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Column(name = "description", length = 1000)
    private String description;

    /**
     * Returns the connector type string (mapped to the discriminator column).
     * Each subtype overrides this to return its specific type.
     */
    public String getConnectorType() {
        return "BASE";
    }

    public Boolean isActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }

    public enum Status {
        ACTIVE, INACTIVE, ERROR
    }

    public void setCredential(String key, String value) {
        this.credentials.put(key, value);
    }

    public String getCredential(String key) {
        return (String) this.credentials.get(key);
    }

    public void setConfig(String key, Object value) {
        this.config.put(key, value);
    }

    public Object getConfig(String key) {
        return this.config.get(key);
    }

    @PrePersist
    public void prePersist() {
        if (credentials == null) credentials = new HashMap<>();
        if (config == null) config = new HashMap<>();
        if (active == null) active = true;
        if (status == null) status = Status.ACTIVE;
    }
}
