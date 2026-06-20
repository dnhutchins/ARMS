package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import lombok.Data;

/**
 * Request DTO for creating/updating Email (SMTP) connectors.
 */
@Data
public class EmailConnectorCreateRequest {

    @NotBlank(message = "Name is required")
    private String name;

    private String description;

    @NotBlank(message = "SMTP host is required")
    private String smtpHost;

    @Max(value = 65535, message = "Port must be <= 65535")
    @Min(value = 1, message = "Port must be >= 1")
    private Integer smtpPort;

    private Boolean smtpTls;

    @Email(message = "Invalid email address")
    @NotBlank(message = "From address is required")
    private String fromAddress;

    private String fromName;

    private String username;

    private String passwordEncrypted;

    @NotNull(message = "Status is required")
    private String status;
}
