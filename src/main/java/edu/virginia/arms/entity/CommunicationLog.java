package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * Every email, notification, or intercept presentation sent regarding a ScopeItem.
 * Auditor-friendly: immutable append-only log.
 * Extends BaseEntity for audit timestamps, optimistic locking, and soft delete.
 */
@Entity
@Table(name = "arms_communication_logs", indexes = {
    @Index(name = "idx_comm_logs_scope_item", columnList = "scope_item_id"),
    @Index(name = "idx_comm_logs_campaign_run", columnList = "campaign_run_id"),
    @Index(name = "idx_comm_logs_type", columnList = "type")
})
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommunicationLog extends BaseEntity {

    @Column(name = "campaign_run_id", nullable = false)
    private UUID campaignRunId;

    @Column(name = "scope_item_id")
    private UUID scopeItemId;

    /**
     * Type of communication: email, notification, intercept, sms, webhook
     */
    @Column(name = "type", nullable = false, length = 30)
    private String type;

    /**
     * Status: sent, delivered, failed, bounced
     */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "sent";

    /**
     * Recipient identifier (email address, user ID, etc.).
     */
    @Column(name = "recipient", nullable = false, length = 500)
    private String recipient;

    /**
     * Subject line or title of the communication.
     */
    @Column(name = "subject", length = 500)
    private String subject;

    /**
     * Template name used for the communication.
     */
    @Column(name = "template_name", length = 100)
    private String templateName;

    /**
     * Arbitrary metadata about the communication (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();

    @CreationTimestamp
    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    /**
     * Error message if delivery failed.
     */
    @Column(name = "error_message", length = 2000)
    private String errorMessage;

    public static CommunicationLog email(UUID campaignRunId, UUID scopeItemId, String recipient,
                                          String subject, String templateName) {
        return CommunicationLog.builder()
                .campaignRunId(campaignRunId)
                .scopeItemId(scopeItemId)
                .type("email")
                .recipient(recipient)
                .subject(subject)
                .templateName(templateName)
                .status("sent")
                .sentAt(Instant.now())
                .build();
    }

    public void markFailed(String error) {
        this.status = "failed";
        this.errorMessage = error;
    }
}
