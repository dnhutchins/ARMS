package edu.virginia.arms.security.sso;

import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.User;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.repository.AuthSourceConnectorRepository;
import edu.virginia.arms.repository.UserRepository;
import edu.virginia.arms.security.sso.SsoLoginRejectedException.Code;
import edu.virginia.arms.service.AuditService;
import edu.virginia.arms.service.RunLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Turns what an identity provider asserted about a person into an ARMS user: finds the
 * account, creates it at first sign-in if the provider allows, and applies the provider's
 * role mapping. The rules that keep one provider from signing in as someone else's account
 * are all here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SsoUserService {

    private static final int MAX_USERNAME = 100;

    private final UserRepository userRepository;
    private final AuthSourceConnectorRepository authSourceRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    /**
     * @param connectorId the auth-source connector the person signed in through
     * @param oidc        whether it is an OIDC provider (changes the default username claim)
     * @param subject     the provider's own name for the person (OIDC {@code sub}, SAML NameID)
     * @param attributes  claims or SAML attributes; values may be single or collections
     * @return the ARMS user to sign in
     * @throws SsoLoginRejectedException if ARMS will not sign this person in
     */
    @Transactional
    public User resolve(UUID connectorId, boolean oidc, String subject, Map<String, ?> attributes) {
        AuthSourceConnector connector = authSourceRepository.findByIdAndDeletedAtIsNull(connectorId)
                .filter(c -> Boolean.TRUE.equals(c.isActive()) && c.getStatus() == Connector.Status.ACTIVE)
                .orElseThrow(() -> new SsoLoginRejectedException(Code.PROVIDER_UNAVAILABLE,
                        "Auth source " + connectorId + " is not active"));
        SsoSettings settings = SsoSettings.of(connector);

        String username = username(settings, oidc, subject, attributes);
        Optional<User> existing = userRepository.findByUsernameAndDeletedAtIsNull(username);
        User user = existing.isPresent()
                ? link(existing.get(), connector)
                : provision(username, connector, settings);

        first(attributes, settings.emailAttribute()).ifPresent(user::setEmail);
        first(attributes, settings.displayNameAttribute()).ifPresent(user::setDisplayName);
        if (!settings.rolesAttribute().isEmpty()) {
            // The provider is the authority on roles: losing a group there removes the role here.
            user.setRoles(mappedRoles(settings, attributes));
        }
        if (existing.isEmpty()) {
            assignSarmIdentifier(user, settings, attributes);
        }
        user.setLastLoginAt(Instant.now());
        user = userRepository.save(user);

        if (existing.isEmpty()) {
            auditService.logCreate("User", user.getId(), user.getUsername(), user.getDisplayName(),
                    Map.of("username", user.getUsername(), "authSource", connector.getName(),
                            "roles", user.getRoles().toString(), "reason", "first single sign-on"));
            log.info("Created user {} at first sign-in through {}", user.getUsername(), connector.getName());
        }
        return user;
    }

    private String username(SsoSettings settings, boolean oidc, String subject, Map<String, ?> attributes) {
        String username;
        if (!settings.usernameAttribute().isEmpty()) {
            // A configured attribute that is missing is an error, not a reason to fall back:
            // falling back would sign the person in under a different name.
            username = first(attributes, settings.usernameAttribute())
                    .orElseThrow(() -> new SsoLoginRejectedException(Code.NO_USERNAME,
                            "The provider did not send the username attribute '"
                                    + settings.usernameAttribute() + "'"));
        } else if (oidc) {
            username = first(attributes, SsoSettings.DEFAULT_OIDC_USERNAME).orElse(subject);
        } else {
            username = subject;
        }
        username = username == null ? "" : username.trim();
        if (username.equalsIgnoreCase(RunLifecycleService.SYSTEM_ACTOR)) {
            throw new SsoLoginRejectedException(Code.NO_USERNAME, "'" + username + "' is reserved for ARMS itself");
        }
        if (username.isEmpty() || username.length() > MAX_USERNAME) {
            throw new SsoLoginRejectedException(Code.NO_USERNAME,
                    "The provider sent no usable username (empty or over " + MAX_USERNAME + " characters)");
        }
        return username;
    }

    /** An account with this username exists already. Decide whether this provider may use it. */
    private User link(User user, AuthSourceConnector connector) {
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            throw new SsoLoginRejectedException(Code.DISABLED, "User " + user.getUsername() + " is disabled");
        }
        if (connector.getId().equals(user.getAuthSourceId())) {
            return user;
        }
        if (user.getAuthSourceId() != null) {
            throw new SsoLoginRejectedException(Code.OTHER_PROVIDER, "User " + user.getUsername()
                    + " signs in through another provider, not " + connector.getName());
        }
        if (user.hasRole(UserRole.ADMIN.name())) {
            // A provider that lets people choose their own username must not be able to
            // claim a local administrator. An administrator links such an account by hand.
            throw new SsoLoginRejectedException(Code.ADMIN_NOT_LINKED, "User " + user.getUsername()
                    + " is a local administrator and is not linked to " + connector.getName());
        }
        user.setAuthSourceId(connector.getId());
        log.info("Linked local user {} to auth source {}", user.getUsername(), connector.getName());
        return user;
    }

    private User provision(String username, AuthSourceConnector connector, SsoSettings settings) {
        if (!settings.autoProvision()) {
            throw new SsoLoginRejectedException(Code.NO_ACCOUNT, "No ARMS account for " + username
                    + ", and " + connector.getName() + " does not create accounts");
        }
        if (userRepository.isUsernameUsed(username)) {
            // A deleted account. Deleting someone must keep them out, whatever the provider says.
            throw new SsoLoginRejectedException(Code.NO_ACCOUNT, "The account " + username + " was deleted");
        }
        return User.builder()
                .username(username)
                // Nobody knows this password, so the account cannot be used with the local form.
                .encodedPassword(passwordEncoder.encode(UUID.randomUUID() + ":" + UUID.randomUUID()))
                .displayName(username)
                .enabled(true)
                .roles(new ArrayList<>(settings.defaultRoles()))
                .authSourceId(connector.getId())
                .build();
    }

    private List<UserRole> mappedRoles(SsoSettings settings, Map<String, ?> attributes) {
        Set<UserRole> roles = new LinkedHashSet<>(settings.defaultRoles());
        for (String value : all(attributes, settings.rolesAttribute())) {
            UserRole role = settings.roleMapping().get(value);
            if (role != null) roles.add(role);
        }
        return new ArrayList<>(roles);
    }

    /** Set at account creation only; afterwards an administrator owns the value. */
    private void assignSarmIdentifier(User user, SsoSettings settings, Map<String, ?> attributes) {
        String identifier = first(attributes, settings.sarmIdentifierAttribute()).orElse(null);
        if (identifier == null && !settings.sarmIdentifierTemplate().isEmpty()) {
            identifier = settings.sarmIdentifierTemplate().replace("{username}", user.getUsername());
        }
        String effective = identifier != null ? identifier : user.getUsername();
        // No row yet, so no id to exclude: any match is another user.
        if (userRepository.isCertifierIdentifierTaken(effective, new UUID(0L, 0L))) {
            log.warn("User {} was created without a certifier identifier of their own: '{}' already "
                    + "belongs to another user. Set one on the user before assigning them items.",
                    user.getUsername(), effective);
            // A value nobody else can hold, so this account does not see the other user's items.
            user.setSarmIdentifier("unassigned:" + UUID.randomUUID());
            return;
        }
        user.setSarmIdentifier(identifier);
    }

    private static Optional<String> first(Map<String, ?> attributes, String name) {
        return all(attributes, name).stream().findFirst();
    }

    private static List<String> all(Map<String, ?> attributes, String name) {
        List<String> values = new ArrayList<>();
        if (name == null || name.isEmpty() || attributes == null) return values;
        Object value = attributes.get(name);
        if (value instanceof Collection<?> many) {
            many.forEach(v -> add(values, v));
        } else {
            add(values, value);
        }
        return values;
    }

    private static void add(List<String> values, Object value) {
        if (value != null && !value.toString().isBlank()) values.add(value.toString().trim());
    }
}
