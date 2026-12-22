package edu.virginia.arms.security.sso;

import edu.virginia.arms.entity.User;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticatedPrincipal;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Finishes an OIDC or SAML sign-in. The identity provider has vouched for the person; this
 * finds or creates their ARMS user and replaces the provider's principal in the session with
 * the same kind the local login form produces.
 *
 * <p>That swap is what lets the rest of ARMS stay unaware of how someone signed in:
 * {@code Authentication.getName()} is the ARMS username and the authorities are the ARMS
 * roles, whichever of the three ways was used.</p>
 */
@Slf4j
public class SsoLoginSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    private final SsoUserService users;
    private final UserDetailsService userDetailsService;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public SsoLoginSuccessHandler(SsoUserService users, UserDetailsService userDetailsService) {
        this.users = users;
        this.userDetailsService = userDetailsService;
        // As for the form login: an intercepted user must land on the page they were sent to.
        setDefaultTargetUrl("/dashboard");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        UserDetails details;
        try {
            details = userDetailsService.loadUserByUsername(resolve(authentication).getUsername());
        } catch (SsoLoginRejectedException e) {
            log.warn("Single sign-on refused: {}", e.getMessage());
            reject(request, response, e.getCode());
            return;
        }

        Authentication local = UsernamePasswordAuthenticationToken.authenticated(
                details, null, details.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(local);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        super.onAuthenticationSuccess(request, response, local);
    }

    private User resolve(Authentication authentication) {
        if (authentication instanceof OAuth2AuthenticationToken oauth) {
            return users.resolve(connectorId(oauth.getAuthorizedClientRegistrationId()), true,
                    oauth.getPrincipal().getName(), oauth.getPrincipal().getAttributes());
        }
        if (authentication.getPrincipal() instanceof Saml2AuthenticatedPrincipal saml) {
            Map<String, ?> attributes = saml.getAttributes();
            return users.resolve(connectorId(saml.getRelyingPartyRegistrationId()), false,
                    saml.getName(), attributes);
        }
        throw new SsoLoginRejectedException(SsoLoginRejectedException.Code.PROVIDER_UNAVAILABLE,
                "Unexpected authentication type " + authentication.getClass().getName());
    }

    private static UUID connectorId(String registrationId) {
        try {
            return UUID.fromString(registrationId);
        } catch (IllegalArgumentException e) {
            throw new SsoLoginRejectedException(SsoLoginRejectedException.Code.PROVIDER_UNAVAILABLE,
                    "Registration id is not a connector id: " + registrationId);
        }
    }

    /** Drop the half-made session and say why on the login page. */
    private void reject(HttpServletRequest request, HttpServletResponse response,
                        SsoLoginRejectedException.Code code) throws IOException {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        response.sendRedirect(request.getContextPath() + "/login?sso=" + code.name().toLowerCase(Locale.ROOT));
    }
}
