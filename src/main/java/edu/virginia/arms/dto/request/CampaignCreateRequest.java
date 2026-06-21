package edu.virginia.arms.dto.request;

import edu.virginia.arms.entity.enums.CampaignType;
import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Request body for creating a Campaign.
 * Also used as a form-backing object for the Thymeleaf campaign form.
 */
@Data
public class CampaignCreateRequest {

    private UUID id;

    @NotBlank(message = "Campaign name is required")
    private String name;

    private String description;

    private CampaignType campaignType;

    private CertifierStrategy certifierStrategy;

    private InterceptBehavior interceptBehavior;

    private RemediationPolicy remediationPolicy;

    private String defaultAction = "abstain";

    private Integer reminderIntervalDays = 7;

    private Integer maxReminders = 3;

    private Boolean active = true;

    private Map<String, Object> contextData;

    // Scope assignment
    private LocalDate startDate;
    private LocalDate endDate;
    private Boolean autoAssign;
    private Boolean includeSubordinateOrgs;

    // Email & status
    private String emailTemplate;
    private String status;

    // SARM source connector for scope item retrieval
    private UUID sarmSourceConnectorId;

    // SMTP connector for sending campaign emails
    private UUID emailConnectorId;

    // Certifier source connector for resolving certifier identities
    private UUID certifierSourceConnectorId;
}
