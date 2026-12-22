package edu.virginia.arms.security.sso;

import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.repository.AuthSourceConnectorRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.saml2.core.Saml2X509Credential;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistration;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrations;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds Spring Security's OIDC and SAML2 registrations from the auth-source connectors an
 * administrator has saved, so providers are added and changed in the UI without a restart.
 *
 * <p>The registration id is the connector's UUID. It appears in the URLs the identity
 * provider is configured with, and unlike the name it never changes:</p>
 * <ul>
 *   <li>OIDC redirect URI: {@code /login/oauth2/code/{id}}</li>
 *   <li>SAML assertion consumer service: {@code /login/saml2/sso/{id}}</li>
 *   <li>SAML service-provider metadata and entity id: {@code /saml2/service-provider-metadata/{id}}</li>
 * </ul>
 *
 * <p>Building a registration fetches the provider's discovery document or metadata, so the
 * result is cached. It is rebuilt when the connector is edited, and at least hourly so a
 * provider's rotated signing key is picked up.</p>
 */
@Slf4j
@Component
public class SsoRegistrations {

    private static final Duration MAX_AGE = Duration.ofHours(1);
    private static final Set<String> SAML_TYPES = Set.of("SAML", "SAML2", "SHIBBOLETH");
    private static final Set<String> OIDC_TYPES = Set.of("OIDC", "OAUTH2");
    private static final String DISCOVERY_SUFFIX = "/.well-known/openid-configuration";

    private final AuthSourceConnectorRepository repository;
    private final Resource spPrivateKey;
    private final Resource spCertificate;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(Instant connectorUpdatedAt, Instant builtAt, Object registration) {}

    public SsoRegistrations(AuthSourceConnectorRepository repository,
                            @Value("${arms.saml.sp.private-key-location:}") String spPrivateKeyLocation,
                            @Value("${arms.saml.sp.certificate-location:}") String spCertificateLocation) {
        this.repository = repository;
        this.spPrivateKey = resource(spPrivateKeyLocation);
        this.spCertificate = resource(spCertificateLocation);
        if (!hasSpCredentials()) {
            log.info("No SAML service-provider key pair is configured (arms.saml.sp.*): SAML requests "
                    + "are unsigned, and identity providers must not encrypt assertions");
        }
    }

    private static Resource resource(String location) {
        return hasText(location) ? new DefaultResourceLoader().getResource(location.trim()) : null;
    }

    public static boolean isSaml(AuthSourceConnector connector) {
        return SAML_TYPES.contains(type(connector));
    }

    public static boolean isOidc(AuthSourceConnector connector) {
        return OIDC_TYPES.contains(type(connector));
    }

    private static String type(AuthSourceConnector connector) {
        return connector.getSubType() == null ? "" : connector.getSubType().trim().toUpperCase(Locale.ROOT);
    }

    /** Providers to offer on the login page. */
    public List<AuthSourceConnector> activeProviders() {
        return repository.findByActiveTrueAndDeletedAtIsNull().stream()
                .filter(c -> c.getStatus() == Connector.Status.ACTIVE)
                .filter(c -> isSaml(c) || isOidc(c))
                .toList();
    }

    /** Where the browser starts a sign-in with this provider. */
    public static String loginPath(AuthSourceConnector connector) {
        return (isSaml(connector) ? "/saml2/authenticate/" : "/oauth2/authorization/") + connector.getId();
    }

    /** Backs Spring Security's {@code ClientRegistrationRepository}. Null when there is none. */
    public ClientRegistration findClient(String registrationId) {
        return find(registrationId, true, connector -> oidc(connector))
                .map(ClientRegistration.class::cast).orElse(null);
    }

    /** Backs Spring Security's {@code RelyingPartyRegistrationRepository}. Null when there is none. */
    public RelyingPartyRegistration findRelyingParty(String registrationId) {
        return find(registrationId, false, connector -> saml(connector))
                .map(RelyingPartyRegistration.class::cast).orElse(null);
    }

    private Optional<Object> find(String registrationId, boolean wantOidc,
                                  java.util.function.Function<AuthSourceConnector, Object> build) {
        UUID id;
        try {
            id = UUID.fromString(registrationId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        Optional<AuthSourceConnector> found = repository.findByIdAndDeletedAtIsNull(id)
                .filter(c -> Boolean.TRUE.equals(c.isActive()) && c.getStatus() == Connector.Status.ACTIVE)
                .filter(c -> wantOidc ? isOidc(c) : isSaml(c));
        if (found.isEmpty()) {
            cache.remove(id);
            return Optional.empty();
        }
        AuthSourceConnector connector = found.get();
        Cached cached = cache.get(id);
        Instant now = Instant.now();
        if (cached != null && cached.connectorUpdatedAt().equals(connector.getUpdatedAt())
                && cached.builtAt().plus(MAX_AGE).isAfter(now)) {
            return Optional.of(cached.registration());
        }
        try {
            Object registration = build.apply(connector);
            cache.put(id, new Cached(connector.getUpdatedAt(), now, registration));
            return Optional.of(registration);
        } catch (RuntimeException e) {
            log.error("Cannot set up sign-in through '{}': {}", connector.getName(), e.getMessage());
            // A provider that is briefly unreachable should not lock out people it was
            // working for a moment ago.
            return Optional.ofNullable(cached).map(Cached::registration);
        }
    }

    private ClientRegistration oidc(AuthSourceConnector connector) {
        String issuer = hasText(connector.getIssuer()) ? connector.getIssuer().trim() : null;
        if (issuer == null && hasText(connector.getDiscoveryUrl())) {
            String discovery = connector.getDiscoveryUrl().trim();
            issuer = discovery.endsWith(DISCOVERY_SUFFIX)
                    ? discovery.substring(0, discovery.length() - DISCOVERY_SUFFIX.length())
                    : discovery;
        }
        if (issuer == null) {
            throw new IllegalStateException("an OIDC provider needs an issuer or a discovery URL");
        }
        if (!hasText(connector.getClientId())) {
            throw new IllegalStateException("an OIDC provider needs a client id");
        }
        Collection<String> scopes = hasText(connector.getScopes())
                ? Arrays.asList(connector.getScopes().trim().split("[\\s,]+"))
                : List.of("openid", "profile", "email");
        return ClientRegistrations.fromIssuerLocation(issuer)
                .registrationId(connector.getId().toString())
                .clientName(displayName(connector))
                .clientId(connector.getClientId().trim())
                .clientSecret(connector.getClientSecretEncrypted())
                .scope(scopes)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .build();
    }

    private RelyingPartyRegistration saml(AuthSourceConnector connector) {
        Collection<RelyingPartyRegistration.Builder> candidates;
        if (hasText(connector.getMetadataXml())) {
            InputStream xml = new ByteArrayInputStream(connector.getMetadataXml().getBytes(StandardCharsets.UTF_8));
            candidates = RelyingPartyRegistrations.collectionFromMetadata(xml);
        } else if (hasText(connector.getMetadataUrl())) {
            candidates = RelyingPartyRegistrations.collectionFromMetadataLocation(connector.getMetadataUrl().trim());
        } else {
            throw new IllegalStateException("a SAML provider needs a metadata URL or metadata XML");
        }

        // Federation metadata lists many providers; "issuer" says which one is meant.
        String wanted = hasText(connector.getIssuer()) ? connector.getIssuer().trim() : null;
        String id = connector.getId().toString();
        RelyingPartyRegistration chosen = null;
        int count = 0;
        for (RelyingPartyRegistration.Builder candidate : candidates) {
            RelyingPartyRegistration built = candidate
                    .registrationId(id)
                    .entityId("{baseUrl}/saml2/service-provider-metadata/{registrationId}")
                    .assertionConsumerServiceLocation("{baseUrl}/login/saml2/sso/{registrationId}")
                    .signingX509Credentials(c -> credential(Saml2X509Credential::signing).ifPresent(c::add))
                    .decryptionX509Credentials(c -> credential(Saml2X509Credential::decryption).ifPresent(c::add))
                    .build();
            count++;
            if (wanted == null || wanted.equals(built.getAssertingPartyDetails().getEntityId())) {
                if (chosen == null) chosen = built;
            }
        }
        if (chosen == null) {
            throw new IllegalStateException("the metadata does not describe the provider '" + wanted + "'");
        }
        if (wanted == null && count > 1) {
            throw new IllegalStateException("the metadata describes " + count
                    + " providers; put the entity id of the one to use in the Issuer field");
        }
        return chosen;
    }

    /**
     * The service provider's key pair, used to sign requests and decrypt assertions.
     * Without one, requests go out unsigned and the provider must not encrypt.
     */
    private Optional<Saml2X509Credential> credential(
            java.util.function.BiFunction<RSAPrivateKey, X509Certificate, Saml2X509Credential> kind) {
        if (!readable(spPrivateKey) || !readable(spCertificate)) {
            return Optional.empty();
        }
        try (InputStream key = spPrivateKey.getInputStream(); InputStream certificate = spCertificate.getInputStream()) {
            RSAPrivateKey privateKey = RsaKeyConverters.pkcs8().convert(key);
            X509Certificate x509 = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(certificate);
            return Optional.of(kind.apply(privateKey, x509));
        } catch (Exception e) {
            throw new IllegalStateException("cannot read the SAML service-provider key or certificate: "
                    + e.getMessage(), e);
        }
    }

    public boolean hasSpCredentials() {
        return readable(spPrivateKey) && readable(spCertificate);
    }

    private static boolean readable(Resource resource) {
        return resource != null && resource.exists() && resource.isReadable();
    }

    private static String displayName(AuthSourceConnector connector) {
        return hasText(connector.getProviderName()) ? connector.getProviderName() : connector.getName();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
