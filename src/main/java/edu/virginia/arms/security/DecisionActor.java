package edu.virginia.arms.security;

import org.springframework.security.core.Authentication;

/**
 * Who is making a decision, taken from the authenticated session or token and never
 * from request parameters.
 *
 * @param username the authenticated ARMS username (or JWT subject)
 * @param admin    whether the actor may decide on another certifier's behalf
 */
public record DecisionActor(String username, boolean admin) {

    public static DecisionActor from(Authentication authentication) {
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return new DecisionActor(authentication.getName(), admin);
    }
}
