package edu.virginia.arms.service;

import edu.virginia.arms.entity.User;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

/**
 * User management and authentication.
 * <p>
 * Provides a database-backed {@link UserDetailsService} for Spring Security form login,
 * a {@link BCryptPasswordEncoder} bean, and seeds a default admin user on first startup
 * if no active users exist in the database.
 */
@Slf4j
@Configuration
public class UserService {

    private final UserRepository userRepository;
    private final ApplicationContext applicationContext;

    public UserService(UserRepository userRepository, ApplicationContext applicationContext) {
        this.userRepository = userRepository;
        this.applicationContext = applicationContext;
    }

    /**
     * Lazily fetches the PasswordEncoder bean.
     * This avoids a circular dependency: UserService is a @Configuration class that
     * defines PasswordEncoder as a @Bean, so constructor-injecting PasswordEncoder
     * would create a cycle (UserService → PasswordEncoder → UserService).
     */
    private PasswordEncoder getPasswordEncoder() {
        return applicationContext.getBean(PasswordEncoder.class);
    }

    /**
     * Database-backed UserDetailsService for Spring Security form login in prod.
     * Loads a user by username, maps JPA roles to Spring Security authorities,
     * and returns a UserDetails object that the authentication manager validates.
     */
    @Bean
    public UserDetailsService prodUserDetailsService() {
        return username -> {
            User user = userRepository
                    .findByUsernameAndEnabledTrueAndDeletedAtIsNull(username)
                    .orElseThrow(() -> new UsernameNotFoundException(
                            "User not found: " + username + " — ensure an admin user has been seeded"));

            List<SimpleGrantedAuthority> authorities = user.getRoles().stream()
                    .map(r -> new SimpleGrantedAuthority("ROLE_" + r.name()))
                    .collect(Collectors.toList());

            return new UserDetails() {
                @Override
                public String getUsername() {
                    return user.getUsername();
                }

                @Override
                public String getPassword() {
                    return user.getEncodedPassword();
                }

                @Override
                public Set<SimpleGrantedAuthority> getAuthorities() {
                    return Set.copyOf(authorities);
                }

                @Override
                public boolean isAccountNonExpired() {
                    return true;
                }

                @Override
                public boolean isAccountNonLocked() {
                    return true;
                }

                @Override
                public boolean isCredentialsNonExpired() {
                    return true;
                }

                @Override
                public boolean isEnabled() {
                    return user.getEnabled();
                }
            };
        };
    }

    /**
     * BCrypt password encoder for production — passwords are hashed, not stored in plain text.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Seeds the {@code admin} user on first startup, when the users table is empty.
     * <p>
     * The password is {@code arms.admin.password} ({@code ARMS_ADMIN_PASSWORD}). Without one,
     * the dev profile uses "admin"; any other profile generates a random password and logs
     * it once, so a deployment never starts with a known login.
     */
    @Bean
    public CommandLineRunner seedAdminUser() {
        return args -> {
            long userCount = userRepository.countByDeletedAtIsNull();
            if (userCount > 0) {
                log.info("User table already has {} user(s) — skipping admin seed", userCount);
                return;
            }

            User admin = User.builder()
                    .username("admin")
                    .encodedPassword(passwordEncoder().encode(initialAdminPassword()))
                    .email("admin@localhost")
                    .displayName("System Administrator")
                    .enabled(true)
                    .roles(List.of(UserRole.ADMIN, UserRole.CAMPAIGN_MANAGER, UserRole.AUDITOR, UserRole.CERTIFIER))
                    .build();

            userRepository.save(admin);
        };
    }

    private String initialAdminPassword() {
        org.springframework.core.env.Environment env = applicationContext.getEnvironment();
        String configured = env.getProperty("arms.admin.password", "");
        if (!configured.isBlank()) {
            log.info("Seeded the admin user with the configured password (arms.admin.password)");
            return configured;
        }
        if (env.acceptsProfiles(org.springframework.core.env.Profiles.of("dev"))) {
            log.info("Seeded the admin user (username=admin, password=admin): dev profile only");
            return "admin";
        }
        byte[] bytes = new byte[18];
        new java.security.SecureRandom().nextBytes(bytes);
        String generated = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        log.warn("No arms.admin.password is set. Seeded the admin user with a generated password, "
                + "shown only this once: {}", generated);
        return generated;
    }

    // ── CRUD operations for user management ──────────────────────────────────────

    /**
     * Create a new user with the given details and roles.
     * Password is BCrypt-hashed before storage.
     *
     * @param username  unique login name
     * @param displayName human-readable display name
     * @param email     optional email address
     * @param sarmIdentifier the id Source Systems use for this person as a certifier, if not the username
     * @param password  plain-text password (will be hashed)
     * @param roles     set of roles to assign
     * @return the created user
     * @throws IllegalArgumentException if username already exists
     */
    public User createUser(String username, String displayName, String email, String sarmIdentifier,
                           String password, Set<UserRole> roles) {
        if (userRepository.findByUsernameAndDeletedAtIsNull(username).isPresent()) {
            throw new IllegalArgumentException("Username already exists: " + username);
        }
        if (RunLifecycleService.SYSTEM_ACTOR.equalsIgnoreCase(username)) {
            // Decisions ARMS records at close are attributed to this name.
            throw new IllegalArgumentException("'" + username + "' is reserved for ARMS itself.");
        }
        if (userRepository.isUsernameUsed(username)) {
            throw new IllegalArgumentException("Username belonged to a deleted account and cannot be reused: " + username);
        }
        requireUniqueCertifierIdentifier(NO_USER, username, sarmIdentifier);

        User user = User.builder()
                .username(username)
                .encodedPassword(passwordEncoder().encode(password))
                .displayName(displayName)
                .email(email)
                .sarmIdentifier(blankToNull(sarmIdentifier))
                .enabled(true)
                .roles(new java.util.ArrayList<>(roles))
                .build();

        return userRepository.save(user);
    }

    /**
     * Update an existing user's display name, email, roles, and enabled status.
     *
     * @param id          user UUID
     * @param displayName new display name
     * @param email       new email
     * @param sarmIdentifier the id Source Systems use for this person as a certifier
     * @param roles       new role set
     * @param enabled     new enabled status
     */
    public void updateUser(UUID id, String displayName, String email, String sarmIdentifier,
                           Set<UserRole> roles, Boolean enabled) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));

        requireUniqueCertifierIdentifier(id, user.getUsername(), sarmIdentifier);
        user.setDisplayName(displayName);
        user.setEmail(email);
        user.setSarmIdentifier(blankToNull(sarmIdentifier));
        user.setRoles(new java.util.ArrayList<>(roles));
        user.setEnabled(enabled);
        userRepository.save(user);
        log.info("Updated user: {}", user.getUsername());
    }

    /**
     * Say which identity provider a user signs in through; null makes it a local account
     * again. This is how an administrator links a local administrator to a provider, which
     * single sign-on never does by itself.
     */
    public void setAuthSource(UUID id, UUID authSourceId) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
        if (!java.util.Objects.equals(user.getAuthSourceId(), authSourceId)) {
            user.setAuthSourceId(authSourceId);
            userRepository.save(user);
            log.info("User {} now signs in through {}", user.getUsername(),
                    authSourceId == null ? "the local form" : "auth source " + authSourceId);
        }
    }

    /** Stands in for "no user" when checking a user who does not exist yet. */
    private static final UUID NO_USER = new UUID(0L, 0L);

    /**
     * Two logins that resolve to one certifier identifier would each see and decide the
     * other's items. The identifier a user answers to is their SARM identifier, or their
     * username when they have none (see {@link CertifierIdentityService#identifierFor}).
     */
    private void requireUniqueCertifierIdentifier(UUID selfId, String username, String sarmIdentifier) {
        String explicit = blankToNull(sarmIdentifier);
        String identifier = explicit != null ? explicit : username;
        if (userRepository.isCertifierIdentifierTaken(identifier, selfId)) {
            throw new IllegalArgumentException("Another user already acts as certifier '" + identifier
                    + "'. Set a different SARM identifier.");
        }
    }

    /**
     * Reset a user's password to a new plain-text value (BCrypt-hashed).
     *
     * @param id         user UUID
     * @param newPassword plain-text password
     */
    public void resetPassword(UUID id, String newPassword) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));

        user.setEncodedPassword(passwordEncoder().encode(newPassword));
        userRepository.save(user);
        log.info("Reset password for user: {}", user.getUsername());
    }

    /**
     * Toggle a user's enabled/disabled status.
     *
     * @param id user UUID
     */
    public void toggleEnabled(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));

        user.setEnabled(!user.getEnabled());
        userRepository.save(user);
        log.info("Toggled enabled for user {}: {}", user.getUsername(), user.getEnabled());
    }

    /**
     * Soft-delete a user by setting deletedAt to the current timestamp.
     *
     * @param id user UUID
     */
    public void softDeleteUser(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));

        user.setDeletedAt(Instant.now());
        userRepository.save(user);
        log.info("Soft-deleted user: {}", user.getUsername());
    }

    /**
     * Search active users by username, display name, or email.
     *
     * @param term     search term
     * @param pageable pagination info
     * @return paginated results
     */
    public Page<User> searchUsers(String term, org.springframework.data.domain.Pageable pageable) {
        // Use the repo's search which returns a List + count separately for pagination
        List<User> users = userRepository.searchActiveUsers(
                "%" + term.toLowerCase() + "%",
                pageable.getSort());
        long total = userRepository.countActiveUsersMatching(
                "%" + term.toLowerCase() + "%");
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), users.size());
        List<User> page = users.subList(start, end);
        return new org.springframework.data.domain.PageImpl<>(page, pageable, total);
    }

    /**
     * List all active (non-deleted) users with pagination.
     */
    public Page<User> listAllActiveUsers(org.springframework.data.domain.Pageable pageable) {
        Page<User> pageResult = userRepository.findAllByDeletedAtIsNull(pageable);
        long total = userRepository.countByDeletedAtIsNull();
        return new PageImpl<>(pageResult.getContent(), pageable, total);
    }

    /**
     * Get a user by UUID, returning an Optional.
     */
    public java.util.Optional<User> getUserById(UUID id) {
        return userRepository.findById(id);
    }

    /** NULL rather than "", so the unique index does not make blank identifiers collide. */
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // ── End CRUD operations ──────────────────────────────────────────────────────

    /**
     * Updates the last_login_at timestamp for a user after successful authentication.
     * Called from a SecurityListener or controller after login success.
     *
     * @param username the authenticated username
     */
    public void recordLogin(String username) {
        userRepository.findByUsernameAndDeletedAtIsNull(username)
                .ifPresent(user -> {
                    user.setLastLoginAt(Instant.now());
                    userRepository.save(user);
                    log.debug("Recorded login for user: {}", username);
                });
    }

    /**
     * Listens for successful authentication events and records the login timestamp.
     */
    @Bean
    public ApplicationListener<org.springframework.security.authentication.event.AuthenticationSuccessEvent> loginSuccessListener() {
        return event -> {
            Authentication authentication = event.getAuthentication();
            Object principal = authentication.getPrincipal();
            if (principal instanceof UserDetails userDetails) {
                recordLogin(userDetails.getUsername());
            }
        };
    }
}
