package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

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

    @NotBlank(message = "Campaign type is required")
    private String campaignType;

    private String connectorId;

    private String recurrence;

    private String recurrenceDay;

    private String certifierStrategy = "owner";

    private String interceptBehavior = "advisory";

    private String defaultAction = "abstain";

    private Integer reminderIntervalDays = 7;

    private Integer maxReminders = 3;

    private Boolean active = true;

    private Map<String, Object> contextData;
}
