package edu.virginia.arms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Form DTO for resetting a user's password.
 */
@Data
public class PasswordResetForm {

    /**
     * The new password value.
     */
    @NotBlank(message = "New password is required")
    @Size(min = 4, message = "Password must be at least 4 characters")
    private String newPassword;

    /**
     * Confirmation of the new password.
     */
    @NotBlank(message = "Please confirm the password")
    private String confirmPassword;
}
