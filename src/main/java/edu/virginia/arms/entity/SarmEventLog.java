package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only record of inbound SARM events (§7). Standalone (does NOT extend
 * BaseEntity — no soft delete), like {@link AuditLog}.
 *
 * <p>The Source-System-supplied event {@code id} is stored with a UNIQUE
 * constraint so it can serve as the at-least-once idempotency key (§7.3):
 * a redelivered event is recognized and not reprocessed.</p>
 */
@Entity
@Table(name = "arms_sarm_events", indexes = {
    @Index(name = "uq_sarm_events_connector_event", columnList = "connector_id,event_id", unique = true),
    @Index(name = "idx_sarm_events_type", columnList = "event_type"),
    @Index(name = "idx_sarm_events_received", columnList = "received_at")
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SarmEventLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    /** Source System the event came from, established by its return-channel token. */
    @Column(name = "connector_id")
    private UUID connectorId;

    /** Source-System-supplied event id — the idempotency key (§7.3). */
    @Column(name = "event_id", nullable = false, length = 255)
    private String eventId;

    /** Opaque, Source-System-determined event type (§7.2). */
    @Column(name = "event_type", length = 255)
    private String eventType;

    /** Emitting Source System identifier (§7.1). */
    @Column(name = "source", length = 500)
    private String source;

    /** RFC3339 timestamp reported by the Source System. */
    @Column(name = "occurred_at", length = 40)
    private String occurredAt;

    /** How the AE handled the event: processed, ignored, error. */
    @Column(name = "outcome", nullable = false, length = 20)
    @Builder.Default
    private String outcome = "processed";

    /** Optional note (e.g., which dispatch was confirmed, or why ignored). */
    @Column(name = "note", length = 2000)
    private String note;

    /** Raw event payload for audit/forensics. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> payload = new HashMap<>();

    @CreationTimestamp
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;
}
