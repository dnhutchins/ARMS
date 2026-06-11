package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Audit log table. Every change to ScopeItem, Decision, CommunicationLog,
 * RemediationDispatch produces an audit record. This is the single-pane-of-glass
 * for compliance and investigation.
 */
@Entity
@Table(name = "arms_audit_log", indexes = {
    @Index(name = "idx_audit_log_entity", columnList = "entity_type,entity_id"),
    @Index(name = "idx_audit_log_user", columnList = "actor_id"),
    @Index(name = "idx_audit_log_created", columnList = "created_at")
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    /**
     * Entity type that was modified: ScopeItem, Decision, Campaign, etc.
     */
    @Column(name = "entity_type", nullable = false, length = 100)
    private String entityType;

    @Column(name = "entity_id", nullable = false)
    private UUID entityId;

    /**
     * Action performed: CREATE, UPDATE, DELETE, DECIDE, REMIND, DISCOVER, etc.
     */
    @Column(name = "action", nullable = false, length = 50)
    private String action;

    /**
     * User ID who performed the action.
     */
    @Column(name = "actor_id", length = 255)
    private String actorId;

    /**
     * Display name of the actor.
     */
    @Column(name = "actor_name", length = 255)
    private String actorName;

    /**
     * Previous state before the change (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "old_values", columnDefinition = "jsonb")
    private Map<String, Object> oldValues;

    /**
     * New state after the change (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "new_values", columnDefinition = "jsonb")
    private Map<String, Object> newValues;

    /**
     * Free-text explanation (e.g., certifier comment).
     */
    @Column(name = "reason", length = 2000)
    private String reason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static AuditLog forCreate(String entityType, UUID entityId, String actorId,
                                      String actorName, Map<String, Object> values) {
        return AuditLog.builder()
                .entityType(entityType)
                .entityId(entityId)
                .action("CREATE")
                .actorId(actorId)
                .actorName(actorName)
                .newValues(values)
                .createdAt(Instant.now())
                .build();
    }

    public static AuditLog forUpdate(String entityType, UUID entityId, String actorId,
                                      String actorName, Map<String, Object> oldValues,
                                      Map<String, Object> newValues, String reason) {
        return AuditLog.builder()
                .entityType(entityType)
                .entityId(entityId)
                .action("UPDATE")
                .actorId(actorId)
                .actorName(actorName)
                .oldValues(oldValues)
                .newValues(newValues)
                .reason(reason)
                .createdAt(Instant.now())
                .build();
    }

    public static AuditLog forDecision(String entityType, UUID entityId, String actorId,
                                        String actorName, String reason, Map<String, Object> decisionData) {
        return AuditLog.builder()
                .entityType(entityType)
                .entityId(entityId)
                .action("DECIDE")
                .actorId(actorId)
                .actorName(actorName)
                .newValues(decisionData)
                .reason(reason)
                .createdAt(Instant.now())
                .build();
    }
}
