package edu.virginia.arms.entity;


import edu.virginia.arms.entity.enums.CampaignType;
import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.DefaultAction;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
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
    @Enumerated(EnumType.STRING)
    @Column(name = "campaign_type", nullable = false, length = 50)
    private CampaignType campaignType;

    /**
     * Remediation policy — what to do when certifiers don't respond or give negative decisions.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "remediation_policy", length = 50)
    @Builder.Default
    private RemediationPolicy remediationPolicy = RemediationPolicy.NONE;

    /**
     * Campaign start date.
     */
    @Column(name = "start_date")
    private LocalDate startDate;

    /**
     * Campaign end date.
     */
    @Column(name = "end_date")
    private LocalDate endDate;

    /**
     * Next scheduled run date for this campaign (used by scheduled tasks).
     */
    @Column(name = "next_run_date")
    private LocalDate nextRunDate;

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
     * Email template name or content for notification emails.
     */
    @Column(name = "email_template", length = 500)
    private String emailTemplate;

    /**
     * Campaign status: DRAFT, ACTIVE, COMPLETED, ARCHIVED.
     */
    @Column(name = "status", length = 20)
    @Builder.Default
    private String status = "DRAFT";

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
     * Custom context data for the campaign (JSONB).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context_data", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> contextData = new HashMap<>();

    /**
     * Connected SARM source system for scope item retrieval.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sarm_source_connector_id")
    private SarmSourceConnector sarmSourceConnector;

    /**
     * SMTP email connector for sending campaign notifications.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "smtp_connector_id")
    private EmailConnector emailConnector;

    /**
     * Certifier identity source connector for resolving certifier identities.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "certifier_source_connector_id")
    private CertifierSourceConnector certifierSourceConnector;

    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("startedAt DESC")
    @Builder.Default
    private List<CampaignRun> runs = new ArrayList<>();

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @PrePersist
    public void prePersist() {
        if (contextData == null) contextData = new HashMap<>();
        if (runs == null) runs = new ArrayList<>();
        if (active == null) active = true;
        if (status == null) status = "DRAFT";
        if (autoAssign == null) autoAssign = false;
        if (includeSubordinateOrgs == null) includeSubordinateOrgs = false;
    }
}
