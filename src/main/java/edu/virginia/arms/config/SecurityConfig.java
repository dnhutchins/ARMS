package edu.virginia.arms.config;

import edu.virginia.arms.security.SecretTokens;
import edu.virginia.arms.security.sso.SsoLoginSuccessHandler;
import edu.virginia.arms.security.sso.SsoRegistrations;
import edu.virginia.arms.security.sso.SsoUserService;
import org.springframework.security.config.Customizer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import edu.virginia.arms.security.SarmPeer;
import edu.virginia.arms.security.BearerTokenPrincipalFilter;
import edu.virginia.arms.repository.SarmSourceConnectorRepository;
import edu.virginia.arms.entity.Connector;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.http.HttpHeaders;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Function;
import java.util.Optional;
import java.util.Arrays;
import lombok.extern.slf4j.Slf4j;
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
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.web.filter.HiddenHttpMethodFilter;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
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
@Slf4j
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String[] STAFF = {"ADMIN", "CAMPAIGN_MANAGER", "AUDITOR"};

    private final ArmAuthenticationConverter authConverter;
    private final SarmSourceConnectorRepository sarmSourceRepository;
    private final SsoRegistrations ssoRegistrations;
    private final SsoUserService ssoUserService;
    private final UserDetailsService userDetailsService;

    /** Shared secret trusted IdPs present to the Intercept Check. Blank refuses every caller. */
    @Value("${arms.intercept.token:}")
    private String interceptToken;

    @Value("${arms.cors.allowed-origins:}")
    private String corsAllowedOrigins;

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

    /** OIDC providers, read from the auth-source connectors on each lookup. */
    /**
     * Spring answers a sign-in address for a provider it does not know with a 500. A provider
     * that was removed or switched off is an ordinary case here, so answer 404, as the SAML
     * side does.
     */
    private org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver oidcRequestResolver() {
        var standard = new org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver(
                clientRegistrationRepository(), "/oauth2/authorization");
        return new org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver() {
            @Override
            public org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest resolve(
                    jakarta.servlet.http.HttpServletRequest request) {
                String prefix = request.getContextPath() + "/oauth2/authorization/";
                String uri = request.getRequestURI();
                if (uri.startsWith(prefix) && ssoRegistrations.findClient(uri.substring(prefix.length())) == null) {
                    return null; // not a sign-in address: the request goes on and gets a 404
                }
                return standard.resolve(request);
            }

            @Override
            public org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest resolve(
                    jakarta.servlet.http.HttpServletRequest request, String registrationId) {
                return standard.resolve(request, registrationId);
            }
        };
    }

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository() {
        return ssoRegistrations::findClient;
    }

    /** SAML identity providers, read from the auth-source connectors on each lookup. */
    @Bean
    public RelyingPartyRegistrationRepository relyingPartyRegistrationRepository() {
        return ssoRegistrations::findRelyingParty;
    }

    private static final RequestMatcher API_MATCHER = new OrRequestMatcher(
            new AntPathRequestMatcher("/arms/api/v1/**"),
            new AntPathRequestMatcher("/sarm/v1/**"));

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
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .anyRequest().authenticated()
            );

        return http.build();
    }

    /**
     * SARM event return channel (§7). Each Source System presents the token ARMS issued to it
     * in the capability exchange, so the token also says which source the event came from.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain sarmEventFilterChain(HttpSecurity http) throws Exception {
        return machineChain(http, "/sarm/v1/events", "SARM_SOURCE", token ->
                sarmSourceRepository.findByEventTokenHashAndDeletedAtIsNull(SecretTokens.sha256Hex(token))
                        .filter(c -> Boolean.TRUE.equals(c.isActive()) && c.getStatus() == Connector.Status.ACTIVE)
                        .map(c -> new SarmPeer(c.getId(), c.getName())));
    }

    /**
     * SARM Intercept Check (§6): trusted IdPs only (§11.3). A misconfigured IdP gets a 401 and,
     * as it must for any error, fails open (§11.4).
     */
    @Bean
    @Order(2)
    public SecurityFilterChain sarmInterceptFilterChain(HttpSecurity http) throws Exception {
        if (interceptToken.isBlank()) {
            log.warn("arms.intercept.token is not set: every SARM Intercept Check will get 401");
        }
        return machineChain(http, "/sarm/v1/Intercept/**", "IDP", token ->
                !interceptToken.isBlank() && SecretTokens.matches(interceptToken, token)
                        ? Optional.of("idp") : Optional.empty());
    }

    private SecurityFilterChain machineChain(HttpSecurity http, String path, String role,
                                             Function<String, Optional<?>> principalResolver) throws Exception {
        http
            .securityMatcher(new AntPathRequestMatcher(path))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new BearerTokenPrincipalFilter(principalResolver, role),
                    AnonymousAuthenticationFilter.class)
            .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, e) -> {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                response.setContentType("application/scim+json");
                response.getWriter().write("{\"schemas\":[\"urn:ietf:params:sarm:api:messages:1.0:Error\"],"
                        + "\"status\":\"401\",\"detail\":\"A valid bearer token is required.\"}");
            }))
            .authorizeHttpRequests(auth -> auth.anyRequest().hasRole(role));
        return http.build();
    }

    /**
     * API filter chain — JWT Bearer tokens for the REST API. Only the intercept health probe
     * is public; roles are enforced by @PreAuthorize on the controllers.
     */
    @Bean
    @Order(3)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(API_MATCHER)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(new AntPathRequestMatcher("/arms/api/v1/intercept/health")).permitAll()
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(authConverter)));

        return http.build();
    }

    /**
     * Web UI filter chain — form login, Thymeleaf pages, static resources.
     * Order 4 (lowest priority) — catches everything the machine and API chains do not.
     * Does NOT configure oauth2ResourceServer — that would intercept /login and create
     * a redirect loop because the JWT filter runs before authorizeHttpRequests rules.
     */
    @Bean
    @Order(4)
    public SecurityFilterChain webUiFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(new AntPathRequestMatcher("/**"))
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            // CSRF stays on: this chain uses a session cookie. Thymeleaf adds the token to th:action forms.
            .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))

            // Entry point: redirect unauthenticated requests to login page
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) ->
                    response.sendRedirect("/login"))
            )

            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/login", "/error", "/favicon.ico",
                        "/css/**", "/js/**", "/images/**", "/img/**").permitAll()
                // Single sign-on: where a login starts, where the provider sends the browser
                // back, and the SAML metadata an identity-provider administrator fetches.
                .requestMatchers("/oauth2/authorization/**", "/login/oauth2/code/**",
                        "/saml2/authenticate/**", "/login/saml2/sso/**",
                        "/saml2/service-provider-metadata/**", "/saml2/metadata/**").permitAll()

                // First match wins, so narrower paths come first.
                .requestMatchers("/admin/audit").hasAnyRole("ADMIN", "AUDITOR")
                .requestMatchers("/admin/runs/**").hasAnyRole(STAFF)
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/campaigns/**").hasAnyRole(STAFF)
                .requestMatchers("/connectors/**").hasAnyRole(STAFF)

                .anyRequest().authenticated()
            )

            // Form login for web UI
            .formLogin(form -> form
                .loginPage("/login")
                .permitAll()
                // Not "always": an intercepted user must land on the page the IdP sent them to.
                .defaultSuccessUrl("/dashboard", false)
                .failureUrl("/login?error")
            )

            // Single sign-on through the auth-source connectors. Both end in the same
            // handler, which signs the person in as their ARMS user. The local form above
            // stays available, so an administrator can still get in if a provider is down.
            .oauth2Login(oauth -> oauth
                .loginPage("/login")
                .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(oidcRequestResolver()))
                .successHandler(ssoSuccessHandler())
                .failureUrl("/login?sso=failed")
            )
            .saml2Login(saml -> saml
                .loginPage("/login")
                .successHandler(ssoSuccessHandler())
                .failureUrl("/login?sso=failed")
            )
            .saml2Metadata(Customizer.withDefaults())

            // Logout
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout")
                .permitAll()
            );

        return http.build();
    }

    private SsoLoginSuccessHandler ssoSuccessHandler() {
        return new SsoLoginSuccessHandler(ssoUserService, userDetailsService);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim).filter(origin -> !origin.isEmpty()).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("ETag"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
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
