package edu.virginia.arms.controller.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import edu.virginia.arms.security.sso.SsoRegistrations;
import java.util.Map;

/**
 * Web controller for public and authenticated UI pages.
 */
@Controller
public class WebController {

    @Value("${spring.profiles.active:prod}")
    private String activeProfile;

    private final SsoRegistrations ssoRegistrations;

    public WebController(SsoRegistrations ssoRegistrations) {
        this.ssoRegistrations = ssoRegistrations;
    }

    /**
     * Login page.
     * GET /login
     */
    @GetMapping("/login")
    public String login(@RequestParam(name = "sso", required = false) String sso, Model model) {
        model.addAttribute("activeProfile", activeProfile);
        model.addAttribute("providers", ssoRegistrations.activeProviders().stream()
                .map(c -> new Provider(
                        c.getProviderName() != null && !c.getProviderName().isBlank() ? c.getProviderName() : c.getName(),
                        SsoRegistrations.loginPath(c)))
                .toList());
        model.addAttribute("ssoError", sso == null ? null : SSO_MESSAGES.getOrDefault(sso, SSO_MESSAGES.get("failed")));
        return "login";
    }

    /** A sign-in button on the login page. */
    public record Provider(String label, String path) {}

    /** Fixed text per refusal, so nothing from the query string is echoed onto the page. */
    private static final Map<String, String> SSO_MESSAGES = Map.of(
            "failed", "Sign-in through your organization did not complete. Try again, or contact your administrator.",
            "no_username", "Your organization signed you in, but did not send ARMS a username. Contact your administrator.",
            "no_account", "You do not have an ARMS account. Contact your administrator.",
            "disabled", "Your ARMS account is disabled. Contact your administrator.",
            "other_provider", "Your ARMS account signs in through a different provider.",
            "admin_not_linked", "This administrator account is not linked to that provider. Sign in with your ARMS password.",
            "provider_unavailable", "That sign-in provider is not available. Contact your administrator.");
}
