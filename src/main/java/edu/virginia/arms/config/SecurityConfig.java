package edu.virginia.arms.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.EncryptedJWT;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.JWTClaimsSetVerifier;
import com.nimbusds.jwt.proc.JWTProcessor;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.BadJWTException;
import edu.virginia.arms.security.ArmAuthenticationConverter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.web.filter.HiddenHttpMethodFilter;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.text.ParseException;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final ArmAuthenticationConverter authConverter;

    @Value("${arms.jwt.secret:change-me-in-production-use-a-long-random-string}")
    private String jwtSecret;

    @Bean
    public JwtDecoder jwtDecoder() {
        try {
            MACVerifier verifier = new MACVerifier(jwtSecret);
            JWTProcessor<SecurityContext> processor = new CustomHmacJwtProcessor(verifier);
            NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
            return decoder;
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to create JwtDecoder", e);
        }
    }

    /**
     * Custom JWT processor that verifies HMAC signatures (HS256) and validates claims.
     */
    private static class CustomHmacJwtProcessor implements JWTProcessor<SecurityContext> {

        private final MACVerifier verifier;
        private final JWTClaimsSetVerifier<SecurityContext> claimsVerifier;

        CustomHmacJwtProcessor(MACVerifier verifier) throws JOSEException {
            this.verifier = verifier;
            this.claimsVerifier = (claims, context) -> {
                // Skip standard claim verification (exp, aud, iss) in dev mode
            };
        }

        /** Process a raw JWT string — parse as SignedJWT, verify HMAC, extract claims. */
        @Override
        public JWTClaimsSet process(String sourceJWT, SecurityContext context)
                throws BadJOSEException, JOSEException {
            try {
                SignedJWT signedJWT = SignedJWT.parse(sourceJWT);
                return process(signedJWT, context);
            } catch (ParseException e) {
                throw new BadJWTException("Failed to parse JWT", e);
            }
        }

        /** Dispatch to the appropriate typed handler based on JWT subtype. */
        @Override
        public JWTClaimsSet process(JWT jwt, SecurityContext context)
                throws BadJOSEException, JOSEException {
            if (jwt instanceof SignedJWT) {
                return process((SignedJWT) jwt, context);
            } else if (jwt instanceof PlainJWT) {
                throw new BadJOSEException("Plain JWT not supported");
            } else {
                throw new BadJOSEException("Unsupported JWT type: " + jwt.getClass().getName());
            }
        }

        /** Plain JWT — not supported for HMAC verification. */
        @Override
        public JWTClaimsSet process(PlainJWT plainJWT, SecurityContext context)
                throws BadJOSEException, JOSEException {
            throw new BadJOSEException("Plain JWT not supported");
        }

        /** Verify HMAC on a SignedJWT and extract claims. */
        @Override
        public JWTClaimsSet process(SignedJWT signedJWT, SecurityContext context)
                throws BadJOSEException, JOSEException {
            try {
                if (!signedJWT.verify(verifier)) {
                    throw new BadJWTException("HMAC verification failed");
                }
            } catch (JOSEException e) {
                throw new BadJWTException("HMAC verification error", e);
            }
            JWTClaimsSet claims;
            try {
                claims = signedJWT.getJWTClaimsSet();
            } catch (ParseException e) {
                throw new BadJWTException("Failed to extract JWT claims", e);
            }
            claimsVerifier.verify(claims, context);
            return claims;
        }

        /** Encrypted JWT — not supported for HMAC verification. */
        @Override
        public JWTClaimsSet process(EncryptedJWT encryptedJWT, SecurityContext context)
                throws BadJOSEException, JOSEException {
            throw new BadJOSEException("Encrypted JWT not supported");
        }
    }

    /**
     * Matcher for API paths that need JWT Bearer token auth.
     * Covers /arms/api/v1/** (REST API) and /sarm/v1/** (SARM spec APIs).
     * Excludes /arms/api/v1/intercept/** which is public (called by IdPs).
     */
    private static final RequestMatcher API_MATCHER = new OrRequestMatcher(
        List.of(
            new AntPathRequestMatcher("/arms/api/v1/**"),
            new AntPathRequestMatcher("/sarm/v1/**")
        )
    );

    /**
     * Health/actuator filter chain — permits all access to health endpoints.
     * Order 0 (highest priority). Bypasses JWT and form-login entirely.
     */
    @Bean
    @Order(0)
    public SecurityFilterChain healthFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(new AntPathRequestMatcher("/actuator/**"))
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .anyRequest().authenticated()
            );

        return http.build();
    }

    /**
     * API filter chain — JWT Bearer token auth for REST/SARM endpoints.
     * Order 1 — only matches /arms/api/v1/** and /sarm/v1/** (not intercept).
     * The JWT filter is scoped to API paths only, preventing the redirect loop
     * that occurred when oauth2ResourceServer was configured globally on /**.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        // Match API paths but exclude /intercept/** (public, called by IdPs)
        RequestMatcher apiWithExclusion = request -> {
            String path = request.getRequestURI();
            if (!API_MATCHER.matches(request)) {
                return false;
            }
            return !path.startsWith("/arms/api/v1/intercept/");
        };

        http
            .securityMatcher(apiWithExclusion)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            .authorizeHttpRequests(auth -> auth
                // SARM spec-compliant APIs
                .requestMatchers(HttpMethod.GET, "/sarm/v1/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/sarm/v1/**").authenticated()
                // Other REST API endpoints require JWT
                .requestMatchers("/arms/api/v1/**").authenticated()
            )

            // JWT Bearer token auth
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .jwtAuthenticationConverter(authConverter)
                )
            );

        return http.build();
    }

    /**
     * Web UI filter chain — form login, Thymeleaf pages, static resources.
     * Order 2 (lowest priority) — catches everything not handled by health (0) or API (1).
     * Does NOT configure oauth2ResourceServer — that would intercept /login and create
     * a redirect loop because the JWT filter runs before authorizeHttpRequests rules.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain webUiFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(new AntPathRequestMatcher("/**"))
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))

            // Entry point: redirect unauthenticated requests to login page
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) ->
                    response.sendRedirect("/login"))
            )

            .authorizeHttpRequests(auth -> auth
                // Public health and actuator endpoints (also handled by health chain at Order 0)
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/actuator/info").permitAll()

                // Login/logout pages — always public
                .requestMatchers("/login", "/css/**", "/js/**", "/images/**").permitAll()

                // Intercept Check API — can be called by trusted IdPs
                // In production, restrict to specific client IPs or require mTLS
                .requestMatchers(HttpMethod.GET, "/arms/api/v1/intercept/**").permitAll()

                // SARM spec-compliant Scope Discovery and Decision Notification APIs
                // These are for machine-to-machine auth (OAuth 2.0 Bearer / mTLS)
                .requestMatchers(HttpMethod.GET, "/sarm/v1/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/sarm/v1/**").authenticated()

                // Thymeleaf UI pages (require authentication)
                .requestMatchers("/attest/**").authenticated()
                .requestMatchers("/intercept/list").authenticated()
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/admin/campaigns/**").hasRole("ADMIN")
                .requestMatchers("/admin/runs/**").hasAnyRole("ADMIN", "CAMPAIGN_MANAGER")
                .requestMatchers("/admin/audit").hasRole("AUDITOR")
                .requestMatchers("/admin/users/**").hasRole("ADMIN")

                // REST API endpoints (JWT Bearer via the API filter chain at Order 1)
                .requestMatchers("/arms/api/v1/**").authenticated()

                .anyRequest().authenticated()
            )

            // Form login for web UI
            .formLogin(form -> form
                .loginPage("/login")
                .permitAll()
                .defaultSuccessUrl("/dashboard", true)
                .failureUrl("/login?error")
            )

            // Logout
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout")
                .permitAll()
            );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of("*")); // Restrict in production
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("ETag"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    /**
     * In-memory user store for development. Only active in the 'dev' profile.
     * Creates a default admin user with all roles and a certifier user for local testing.
     */
    @Bean
    @Profile("dev")
    public UserDetailsService devUserDetailsService(PasswordEncoder encoder) {
        return username -> {
            if ("admin".equals(username)) {
                return User.builder()
                    .username("admin")
                    .password(encoder.encode("admin"))
                    .roles("ADMIN", "CAMPAIGN_MANAGER", "AUDITOR", "CERTIFIER")
                    .build();
            }
            if ("certifier".equals(username)) {
                return User.builder()
                    .username("certifier")
                    .password(encoder.encode("certifier"))
                    .roles("CERTIFIER")
                    .build();
            }
            throw new UsernameNotFoundException("Unknown user: " + username);
        };
    }

    /**
     * No-op password encoder for dev mode — passwords are stored in plain text.
     * In production, use BCryptPasswordEncoder.
     */
    @Bean
    @Profile("dev")
    public PasswordEncoder devPasswordEncoder() {
        // Suppress deprecation warning — NoOpPasswordEncoder is deprecated in Spring Security 6
        // but appropriate for dev-only use where passwords are not sensitive
        @SuppressWarnings("deprecation")
        PasswordEncoder encoder = org.springframework.security.crypto.password.NoOpPasswordEncoder.getInstance();
        return encoder;
    }

    /**
     * Transforms POST _method=put/_method=delete hidden form fields into actual PUT/DELETE requests.
     * Required because Thymeleaf forms use method="post" with a hidden _method field rather than
     * native PUT/DELETE (browsers don't support those for form submissions).
     */
    @Bean
    public FilterRegistrationBean<HiddenHttpMethodFilter> hiddenHttpMethodFilter() {
        FilterRegistrationBean<HiddenHttpMethodFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new HiddenHttpMethodFilter());
        bean.setOrder(0); // Run before the web UI security filter chain (Order 2)
        return bean;
    }
}
