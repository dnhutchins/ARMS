package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import edu.virginia.arms.entity.enums.UserRole;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Application user — the production identity backed by the database.
 * Used by the prod-profile UserDetailsService for form-based login.
 * In production, this table is seeded with at least one admin user on first startup.
 * <p>
 * Roles are stored as a JSONB array for flexibility (e.g. ["ADMIN","CERTIFIER"]).
 * This matches the role model used by the dev in-memory store and the JWT-based auth.
 */
@Entity
@Table(name = "arms_users")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User extends BaseEntity {

    @Column(name = "username", nullable = false, length = 100, unique = true)
    @NotBlank(message = "Username is required")
    private String username;

    @JsonIgnore
    @Column(name = "encoded_password", nullable = false, length = 60)
    private String encodedPassword;

    /**
     * Transient password field — used for form binding during user creation.
     * Not persisted to the database (encodedPassword is set by the service layer).
     * Validation is done manually in the controller to avoid interfering with JPA persist.
     */
    @Transient
    private String password;

    @Column(name = "email", length = 255)
    private String email;

    /**
     * Opaque identifier Source Systems use for this person as a certifier (§3.1.1),
     * e.g. "user:dhutchins". When blank, the username is used.
     */
    @Column(name = "sarm_identifier", length = 255)
    private String sarmIdentifier;

    /**
     * The identity provider (auth-source connector) this user signs in through, or null for
     * a local-password account. Set at first single sign-on, or by an administrator.
     */
    @Column(name = "auth_source_id")
    private UUID authSourceId;

    @Column(name = "display_name", length = 255)
    @NotBlank(message = "Display name is required")
    private String displayName;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private Boolean enabled = true;

    @CreationTimestamp
    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /**
     * JSONB array of role names, e.g. ["ADMIN","CAMPAIGN_MANAGER","CERTIFIER"].
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "roles", nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private List<UserRole> roles = new ArrayList<>();

    @PrePersist
    public void prePersist() {
        if (roles == null) roles = new ArrayList<>();
        if (enabled == null) enabled = true;
    }

    /**
     * Returns true if this user has the given role name (e.g. "ADMIN").
     */
    public boolean hasRole(String roleName) {
        return roles != null && roles.stream()
                .anyMatch(r -> r.name().equals(roleName));
    }

    /**
     * Adds a role to this user.
     */
    public void addRole(UserRole role) {
        if (this.roles == null) {
            this.roles = new ArrayList<>();
        }
        if (!this.roles.contains(role)) {
            this.roles.add(role);
        }
    }
}
