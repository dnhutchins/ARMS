package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request body for updating a campaign.
 */
@Data
public class CampaignUpdateRequest {

    @NotBlank(message = "Campaign name is required")
    private String name;

    private String description;

    @NotBlank(message = "Campaign type is required")
    private String campaignType;

    private String connectorId;

    private String certifierStrategy = "assign_first";

    private String recurrence = "one-time";

    private String recurrenceDay;

    private String interceptBehavior = "advisory";

    private String defaultAction = "abstain";

    private Integer reminderIntervalDays;

    private Integer maxReminders = 3;

    private Integer reminderHoursBeforeDue = 24;
}
