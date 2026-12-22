package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A recorded outcome for a ScopeItem.
 * Each decision has a value, certifier, timestamp, and channel.
 * Extends BaseEntity for audit timestamps, optimistic locking, and soft delete.
 */
@Entity
@Table(name = "arms_decisions", indexes = {
    @Index(name = "idx_decisions_scope_item", columnList = "scope_item_id"),
    @Index(name = "idx_decisions_certifier", columnList = "certifier_id"),
    @Index(name = "idx_decisions_idempotency", columnList = "idempotency_key", unique = true)
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Decision extends BaseEntity {

    @Column(name = "scope_item_id", nullable = false, updatable = false)
    private UUID scopeItemId;

    /**
     * The decision value: approve, revoke, remove, defer, abstain, flag_for_review
     */
    @Column(name = "decision", nullable = false, length = 255)
    private String decision;

    /**
     * Identifier of the person who made the decision.
     */
    @Column(name = "certifier_id", nullable = false, length = 255)
    private String certifierId;

    /**
     * When the decision was made (RFC3339).
     */
    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    /**
     * How the decision was made: web, email, intercept, bulk, default_action
     */
    @Column(name = "channel", nullable = false, length = 30)
    private String channel;

    /**
     * Free-text comment from the certifier.
     */
    @Column(name = "comment", length = 2000)
    private String comment;

    /**
     * Reference to the campaign that produced this decision.
     */
    @Column(name = "campaign_id")
    private UUID campaignId;

    /**
     * If the certifier was acting on behalf of another person.
     */
    /** The run this decision was made in. AE-internal; never sent on the wire (§3.4). */
    @Column(name = "campaign_run_id")
    private UUID campaignRunId;

    @Column(name = "delegated_from", length = 255)
    private String delegatedFrom;

    /**
     * Idempotency key for replay protection (SARM §11.5).
     */
    @Column(name = "idempotency_key", length = 255, unique = true, nullable = false)
    private String idempotencyKey;

    public static Decision of(UUID scopeItemId, String decision, String certifierId,
                                String channel, String comment, String campaignId) {
        return Decision.builder()
                .scopeItemId(scopeItemId)
                .decision(decision)
                .certifierId(certifierId)
                .decidedAt(Instant.now())
                .channel(channel)
                .comment(comment)
                .campaignId(campaignId != null ? UUID.fromString(campaignId) : null)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
    }
}
