package edu.virginia.arms.entity;

import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.DefaultAction;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.*;

/**
 * A specific execution of a Campaign.
 * Has a time window, state, and a collection of ScopeItems.
 */
@Entity
@Table(name = "arms_campaign_runs")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CampaignRun extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id", nullable = false)
    private Campaign campaign;

    @Column(name = "name", length = 255)
    private String name;

    /**
     * Auto-incrementing run number for display purposes.
     * Set by a database trigger on INSERT if null.
     */
    @Column(name = "run_number")
    private Integer runNumber;

    /**
     * Computed number of pending scope items (total - decided).
     * Not persisted — derived from totalItems and decidedItems.
     */
    @Transient
    public Integer getPendingItems() {
        int total = totalItems != null ? totalItems : 0;
        int decided = decidedItems != null ? decidedItems : 0;
        return total - decided;
    }

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    /**
     * Remediation policy — what to do when certifiers don't respond or give negative decisions.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "remediation_policy", length = 50)
    @Builder.Default
    private RemediationPolicy remediationPolicy = RemediationPolicy.NONE;

    /**
     * Campaign start date for this run.
     */
    @Column(name = "start_date")
    private java.time.LocalDate startDate;

    /**
     * Campaign end date for this run.
     */
    @Column(name = "end_date")
    private java.time.LocalDate endDate;

    /**
     * Email template name or content for notification emails.
     */
    @Column(name = "email_template", length = 500)
    private String emailTemplate;

    /**
     * Default certifier assignment strategy: owner, manager, self, random
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "certifier_strategy", nullable = false, length = 50)
    @Builder.Default
    private CertifierStrategy certifierStrategy = CertifierStrategy.OWNER;

    /**
     * Intercept behavior: require_completion, allow_deferral, advisory
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "intercept_behavior", nullable = false, length = 50)
    @Builder.Default
    private InterceptBehavior interceptBehavior = InterceptBehavior.ADVISORY;

    /**
     * Default action when certifier doesn't respond: approve, revoke, abstain
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "default_action", nullable = false, length = 50)
    @Builder.Default
    private DefaultAction defaultAction = DefaultAction.ABSTAIN;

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
     * Whether to auto-assign certifiers when scope items are discovered.
     */
    @Column(name = "auto_assign")
    @Builder.Default
    private Boolean autoAssign = false;

    /**
     * Whether to include subordinate organizations in scope.
     */
    @Column(name = "include_subordinate_orgs")
    @Builder.Default
    private Boolean includeSubordinateOrgs = false;

    /**
     * Whether the scheduler opens this run on its start date and closes it after its end
     * date. Without it the run is opened and closed by hand.
     */
    @Column(name = "auto_schedule", nullable = false)
    @Builder.Default
    private Boolean autoSchedule = true;

    /**
     * Decision recorded at close for items nobody decided. One of the Source System's own
     * option values (§3.3.1): ARMS has no vocabulary of its own. Null leaves them undecided.
     */
    @Column(name = "default_decision_value", length = 255)
    private String defaultDecisionValue;

    /** When certifiers were told the run had opened. Null until that mail has been attempted. */
    @Column(name = "launch_notified_at")
    private Instant launchNotifiedAt;

    @Column(name = "last_reminder_at")
    private Instant lastReminderAt;

    @Column(name = "reminders_sent", nullable = false)
    @Builder.Default
    private Integer remindersSent = 0;

    /**
     * State machine: pending, active, closed, archived
     */
    @Column(name = "state", nullable = false, length = 20)
    @Builder.Default
    private String state = "pending";

    /**
     * Total scope items discovered for this run.
     */
    @Column(name = "total_items")
    @Builder.Default
    private Integer totalItems = 0;

    /**
     * Number of items decided so far in this run.
     * Incremented as decisions are recorded on the campaign's scope items.
     */
    @Column(name = "decided_items")
    @Builder.Default
    private Integer decidedItems = 0;

    public void start() {
        this.state = "active";
        this.startedAt = Instant.now();
    }

    public void close() {
        this.state = "closed";
        this.endedAt = Instant.now();
    }

    public void archive() {
        this.state = "archived";
    }

    public boolean isActive() {
        return "active".equals(state);
    }

    public boolean isPending() {
        return "pending".equals(state);
    }

    @PrePersist
    public void prePersist() {
        if (decidedItems == null) decidedItems = 0;
        if (totalItems == null) totalItems = 0;
        if (certifierStrategy == null) certifierStrategy = CertifierStrategy.OWNER;
        if (interceptBehavior == null) interceptBehavior = InterceptBehavior.ADVISORY;
        if (defaultAction == null) defaultAction = DefaultAction.ABSTAIN;
        if (remediationPolicy == null) remediationPolicy = RemediationPolicy.NONE;
        if (reminderIntervalDays == null) reminderIntervalDays = 7;
        if (maxReminders == null) maxReminders = 3;
        if (autoAssign == null) autoAssign = false;
        if (autoSchedule == null) autoSchedule = true;
        if (remindersSent == null) remindersSent = 0;
        if (includeSubordinateOrgs == null) includeSubordinateOrgs = false;
    }
}
