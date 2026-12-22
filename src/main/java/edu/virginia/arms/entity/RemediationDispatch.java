package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Record of remediation actions sent to source systems, with outcome.
 * Extends BaseEntity for audit timestamps, optimistic locking, and soft delete.
 */
@Entity
@Table(name = "arms_remediation_dispatches", indexes = {
    @Index(name = "idx_remediation_scope_item", columnList = "scope_item_id"),
    @Index(name = "idx_remediation_status", columnList = "status")
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RemediationDispatch extends BaseEntity {

    @Column(name = "scope_item_id", nullable = false)
    private UUID scopeItemId;

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    /**
     * The decision that triggered this remediation (revoke, remove).
     */
    /** Connector the decision was sent through; scopes event correlation (§7.1). */
    @Column(name = "connector_id")
    private UUID connectorId;

    /** The ScopeItem id as the Source System knows it. */
    @Column(name = "source_scope_item_id", length = 255)
    private String sourceScopeItemId;

    /** The Decision "id" sent on the wire: the idempotency key (§5.4). */
    @Column(name = "wire_decision_id", length = 255)
    private String wireDecisionId;

    @Column(name = "triggering_decision", nullable = false, length = 255)
    private String triggeringDecision;

    /**
     * Target source system (connector name or URL).
     */
    @Column(name = "target", nullable = false, length = 500)
    private String target;

    /**
     * Action to take in the source system.
     */
    @Column(name = "action", nullable = false, length = 100)
    private String action;

    /**
     * Status: pending, dispatched, confirmed, failed
     */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "pending";

    @CreationTimestamp
    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    /**
     * Response from the source system (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_data", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> responseData = new HashMap<>();

    @Column(name = "error_message", length = 2000)
    private String errorMessage;

    public void dispatch() {
        this.status = "dispatched";
        this.dispatchedAt = Instant.now();
    }

    public void confirm(Map<String, Object> response) {
        this.status = "confirmed";
        this.confirmedAt = Instant.now();
        if (response != null) this.responseData = response;
    }

    public void fail(String error) {
        this.status = "failed";
        this.errorMessage = error;
    }
}
