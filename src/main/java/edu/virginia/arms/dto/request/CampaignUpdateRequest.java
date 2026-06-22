package edu.virginia.arms.dto.request;

import edu.virginia.arms.entity.enums.CampaignType;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

/**
 * Request body for updating a campaign.
 */
@Data
public class CampaignUpdateRequest {

    @NotBlank(message = "Campaign name is required")
    private String name;

    private String description;

    private CampaignType campaignType;

    // SARM source connector for scope item retrieval
    private UUID sarmSourceConnectorId;

    // SMTP connector for sending campaign emails
    private UUID emailConnectorId;

    // Certifier source connector for resolving certifier identities
    private UUID certifierSourceConnectorId;
}
