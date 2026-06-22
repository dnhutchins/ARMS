package edu.virginia.arms.dto.request;

import edu.virginia.arms.entity.enums.CampaignType;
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

    private CampaignType campaignType;

    private Boolean active = true;

    private Map<String, Object> contextData;

    // SARM source connector for scope item retrieval
    private UUID sarmSourceConnectorId;

    // SMTP connector for sending campaign emails
    private UUID emailConnectorId;

    // Certifier source connector for resolving certifier identities
    private UUID certifierSourceConnectorId;
}
