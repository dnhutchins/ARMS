package edu.virginia.arms.entity;


import com.fasterxml.jackson.annotation.JsonIgnore;
import edu.virginia.arms.entity.enums.CampaignType;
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
     * Next scheduled run date for this campaign (used by scheduled tasks).
     */
    @Column(name = "next_run_date")
    private LocalDate nextRunDate;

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

    @JsonIgnore // Campaign -> runs -> campaign would recurse without end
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
    }
}
