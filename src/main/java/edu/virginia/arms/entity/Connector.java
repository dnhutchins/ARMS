package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Registered source system connector configuration.
 * Each connector represents a source system (Grouper, midPoint, COmanage, etc.)
 * that the Attestation Engine integrates with.
 */
@Entity
@Table(name = "arms_connectors")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Connector extends BaseEntity {

    @Column(name = "name", nullable = false, length = 100, unique = true)
    private String name;

    /**
     * Connector type: grouper, midpoint, comanage, custom, scim
     */
    @Column(name = "type", nullable = false, length = 50)
    private String type;

    /**
     * Base URL of the source system API.
     */
    @Column(name = "base_url", nullable = false, length = 1000)
    private String baseUrl;

    /**
     * Authentication method: basic, bearer, mTLS, saml
     */
    @Column(name = "auth_method", length = 30)
    @Builder.Default
    private String authMethod = "bearer";

    /**
     * Authentication credentials (encrypted, JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "credentials", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> credentials = new HashMap<>();

    /**
     * Connector-specific configuration (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> config = new HashMap<>();

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    /**
     * Connector operational status.
     * ACTIVE = operational, INACTIVE = disabled, ERROR = health check failed
     */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.ACTIVE;

    public enum Status {
        ACTIVE, INACTIVE, ERROR
    }

    @Column(name = "last_sync_status")
    private String lastSyncStatus;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Column(name = "description", length = 1000)
    private String description;

    @OneToMany(mappedBy = "connector")
    @Builder.Default
    private List<Campaign> campaigns = new ArrayList<>();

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
        if (authMethod == null) authMethod = "bearer";
        if (status == null) status = Status.ACTIVE;
    }
}
