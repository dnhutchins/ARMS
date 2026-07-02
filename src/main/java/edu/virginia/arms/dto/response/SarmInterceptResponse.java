package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * SARM v0.3-compliant Intercept Check response (§6.3, §6.5).
 *
 * Conveys a single aggregate action verdict. Per the minimal-wire-surface
 * principle (§1.4, §6.3) it MUST NOT expose the AE's internal campaign
 * structure, item counts, or scoping logic — only the verdict, an optional
 * redirect target, and an optional human-readable display message.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SarmInterceptResponse {

    /** No pending items apply; IdP continues transparently. No redirect. */
    public static final String ACTION_NONE = "none";
    /** Pending items exist; IdP SHOULD offer redirect but MUST allow auth to continue. */
    public static final String ACTION_REDIRECT_OPTIONAL = "redirect_optional";
    /** IdP MUST send user to redirectUrl before authentication completes. */
    public static final String ACTION_REDIRECT_REQUIRED = "redirect_required";

    /** One of "none" / "redirect_optional" / "redirect_required" (§6.5). */
    private String action;

    /**
     * The URL the user should be sent to. Conditionally REQUIRED: MUST be present
     * when action is redirect_optional or redirect_required; omitted for "none".
     */
    private String redirectUrl;

    /**
     * OPTIONAL human-readable display string. Presentation only — the IdP MAY
     * display it verbatim and MUST NOT parse it or branch on its content (§6.3).
     */
    private String message;

    /** Fail-open / no-pending-items verdict (§6.4, §11.4). */
    public static SarmInterceptResponse none() {
        return SarmInterceptResponse.builder().action(ACTION_NONE).build();
    }
}
