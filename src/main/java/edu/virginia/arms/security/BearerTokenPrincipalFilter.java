package edu.virginia.arms.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Authenticates a machine caller from an opaque bearer token. The resolver returns the
 * principal for a valid token, or empty, in which case the chain's entry point answers 401.
 *
 * <p>Deliberately not a {@code @Component}: Spring Boot would register it for every
 * request. {@code SecurityConfig} adds it only to the chains that need it.</p>
 */
public class BearerTokenPrincipalFilter extends OncePerRequestFilter {

    private static final String PREFIX = "Bearer ";

    private final Function<String, Optional<?>> principalResolver;
    private final String role;

    public BearerTokenPrincipalFilter(Function<String, Optional<?>> principalResolver, String role) {
        this.principalResolver = principalResolver;
        this.role = role;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            String token = header.substring(PREFIX.length()).trim();
            Optional<?> principal = token.isEmpty() ? Optional.empty() : principalResolver.apply(token);
            if (principal.isPresent()) {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        principal.get(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
                SecurityContextHolder.setContext(context);
            }
        }
        chain.doFilter(request, response);
    }
}
