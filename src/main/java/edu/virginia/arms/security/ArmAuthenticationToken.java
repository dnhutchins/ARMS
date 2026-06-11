package edu.virginia.arms.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.security.Principal;
import java.util.Collection;
import java.util.Map;

/**
 * Custom authentication token that carries JWT claims for easy access
 * to user attributes like eppn, roles, etc.
 */
public class ArmAuthenticationToken extends JwtAuthenticationToken implements Principal {

    private final String eppn;
    private final String displayName;

    public ArmAuthenticationToken(org.springframework.security.oauth2.jwt.Jwt jwt,
                                   Collection<GrantedAuthority> authorities,
                                   String eppn, String displayName) {
        super(jwt, authorities);
        this.eppn = eppn;
        this.displayName = displayName;
    }

    public String getEppn() {
        return eppn;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Map<String, Object> getAllClaims() {
        return getToken().getClaims();
    }
}
