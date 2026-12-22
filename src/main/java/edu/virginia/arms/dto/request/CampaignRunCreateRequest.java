package edu.virginia.arms.dto.request;

import edu.virginia.arms.entity.enums.CertifierStrategy;
import edu.virginia.arms.entity.enums.InterceptBehavior;
import edu.virginia.arms.entity.enums.RemediationPolicy;
import lombok.Data;

import java.time.LocalDate;

/**
 * Request body for creating a CampaignRun.
 * Contains run-level configuration that was previously on Campaign.
 */
@Data
public class CampaignRunCreateRequest {

    private CertifierStrategy certifierStrategy;

    private InterceptBehavior interceptBehavior;

    private RemediationPolicy remediationPolicy;

    private String defaultAction = "abstain";

    private Integer reminderIntervalDays = 7;

    private Integer maxReminders = 3;

    private LocalDate startDate;
    private LocalDate endDate;
    private Boolean autoAssign;
    private Boolean includeSubordinateOrgs;

    private String emailTemplate;
    /** Open on the start date and close after the end date without anyone pressing a button. */
    private Boolean autoSchedule = true;
    /** Decision recorded at close for undecided items; one of the source's option values. */
    private String defaultDecisionValue;
}
