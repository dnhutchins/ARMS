package edu.virginia.arms.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/**
 * Definition of an attestation campaign.
 * A campaign defines what to attest, who attests, when, and what happens with decisions.
 */
@Entity
@Table(name = "arms_campaigns")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Campaign extends BaseEntity {

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    /**
     * Type of campaign: group_attestation, user_access, service_subscription, custom
     */
    @Column(name = "campaign_type", nullable = false, length = 50)
    private String campaignType;

    /**
     * Source system connector to pull scope items from.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "connector_id")
    private Connector connector;

    /**
     * How often this campaign recurs. null = one-time.
     */
    @Column(name = "recurrence")
    private String recurrence;

    /**
     * For recurring campaigns: day of week or day of month.
     */
    @Column(name = "recurrence_day")
    private String recurrenceDay;

    /**
     * Default certifier assignment strategy: owner, manager, self, random
     */
    @Column(name = "certifier_strategy", nullable = false, length = 50)
    @Builder.Default
    private String certifierStrategy = "owner";

    /**
     * Intercept behavior: require_completion, allow_deferral, advisory
     */
    @Column(name = "intercept_behavior", nullable = false, length = 50)
    @Builder.Default
    private String interceptBehavior = "advisory";

    /**
     * Default action when certifier doesn't respond: approve, revoke, abstain
     */
    @Column(name = "default_action", nullable = false, length = 50)
    @Builder.Default
    private String defaultAction = "abstain";

    /**
     * Number of days before default action is applied.
     */
    @Column(name = "reminder_interval_days")
    @Builder.Default
    private Integer reminderIntervalDays = 7;

    /**
     * Number of reminders to send before default action.
     */
    @Column(name = "max_reminders")
    @Builder.Default
    private Integer maxReminders = 3;

    /**
     * Custom context data for the campaign (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context_data", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> contextData = new HashMap<>();

    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("startedAt DESC")
    @Builder.Default
    private List<CampaignRun> runs = new ArrayList<>();

    /**
     * Next scheduled run date (for recurring campaigns).
     */
    @Column(name = "next_run_date")
    private LocalDate nextRunDate;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @PrePersist
    public void prePersist() {
        if (contextData == null) contextData = new HashMap<>();
        if (runs == null) runs = new ArrayList<>();
        if (active == null) active = true;
    }
}
