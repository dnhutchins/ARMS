package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * One discrete thing needing attestation, scoped to a Campaign.
 * Represents a subject (user, group member, etc.) that needs a certifier's decision.
 * Scope items are discovered and managed at the campaign level. Campaign runs are
 * individual cycles of communications/intercept actions against these campaign-level items.
 */
@Entity
@Table(name = "arms_scope_items", indexes = {
    @Index(name = "idx_scope_items_campaign", columnList = "campaign_id"),
    @Index(name = "idx_scope_items_certifier", columnList = "assigned_certifier_id"),
    @Index(name = "idx_scope_items_subject", columnList = "subject_id"),
    @Index(name = "idx_scope_items_status", columnList = "status")
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScopeItem extends BaseEntity {

    /**
     * Campaign this scope item belongs to. Scope items are discovered and managed
     * at the campaign level. Campaign runs are individual communication/intercept cycles
     * against these campaign-level items.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id")
    private Campaign campaign;

    /**
     * Type of subject: user_access, group_membership, service_subscription
     */
    @Column(name = "subject_type", nullable = false, length = 100)
    private String subjectType;

    @Column(name = "subject_id", nullable = false, length = 255)
    private String subjectId;

    @Column(name = "subject_label", nullable = false, length = 500)
    private String subjectLabel;

    @Column(name = "resource_id", length = 255)
    private String resourceId;

    /**
     * Unique identifier from the SARM source system.
     * Used to correlate items across syncs (upsert). Never null for source-fetched items.
     * Uniqueness is enforced by a PARTIAL unique index (live rows only) managed via
     * Flyway migration V9 — do NOT declare unique=true here, or Hibernate ddl-auto=update
     * would try to add a conflicting full unique constraint.
     */
    @Column(name = "source_id", length = 255)
    private String sourceId;

    @Column(name = "resource_label", length = 500)
    private String resourceLabel;

    /**
     * Suggested certifier (external ID from source system).
     * The AE may override this with a different user.
     */
    @Column(name = "certifier_hint", length = 255)
    private String certifierHint;

    /**
     * The actual certifier assigned by the AE.
     */
    @Column(name = "assigned_certifier_id", nullable = false, length = 255)
    private String assignedCertifierId;

    /**
     * Current status of this scope item.
     */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "pending";

    /**
     * Number of reminders sent to the certifier.
     */
    @Column(name = "reminder_count")
    @Builder.Default
    private Integer reminderCount = 0;

    /**
     * Due date for this scope item (when reminders stop / default action triggers).
     */
    @Column(name = "due_date")
    private Instant dueDate;

    /**
     * Arbitrary context data from the source system (JSONB).
     * E.g., memberSince, lastAccessAt, addedBy, role, etc.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context_data", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> contextData = new HashMap<>();

    /**
     * Suggested decision values. If absent, use campaign defaults.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "decision_options", columnDefinition = "jsonb")
    @Builder.Default
    private List<String> decisionOptions = List.of("approve", "revoke", "remove", "defer", "abstain");

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decision_id")
    private Decision decision;

    /**
     * Whether this item was present in the most recent Source System scope sync.
     * Set {@code true} whenever the SS re-lists the item during {@code retrieveScopeItems}.
     * When the SS stops listing an item that already carries local decision history, the
     * item is NOT soft-deleted (that would discard attestation evidence); instead this flag
     * is set {@code false} so the UI/reports can distinguish "still reported by the source"
     * from "no longer reported but retained for its decision record."
     */
    @Column(name = "reported_last_sync", nullable = false)
    @Builder.Default
    private Boolean reportedLastSync = true;

    /**
     * Number of days deferred (for allow_deferral campaigns).
     */
    @Column(name = "deferral_count")
    @Builder.Default
    private Integer deferralCount = 0;

    public void assignCertifier(String certifierId) {
        this.assignedCertifierId = certifierId;
    }

    public void recordDecision(Decision decision) {
        this.decision = decision;
        this.status = "decided";
    }

    public void remind() {
        this.reminderCount++;
    }

    public boolean isPending() {
        return "pending".equals(status);
    }

    public boolean isDecided() {
        return "decided".equals(status);
    }

    public boolean isOverdue(Instant now) {
        return "pending".equals(status) && dueDate != null && dueDate.isBefore(now);
    }

    @PrePersist
    public void prePersist() {
        if (contextData == null) contextData = new HashMap<>();
        if (decisionOptions == null) decisionOptions = List.of("approve", "revoke", "remove", "defer", "abstain");
        if (reminderCount == null) reminderCount = 0;
        if (deferralCount == null) deferralCount = 0;
        if (status == null) status = "pending";
        if (reportedLastSync == null) reportedLastSync = true;
    }
}
