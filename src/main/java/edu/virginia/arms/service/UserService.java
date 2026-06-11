package edu.virginia.arms.service;

import edu.virginia.arms.entity.User;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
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
import java.util.stream.Collectors;

/**
 * Production-profile user management and authentication.
 * <p>
 * Provides a database-backed {@link UserDetailsService} for Spring Security form login,
 * a {@link BCryptPasswordEncoder} bean, and seeds a default admin user on first startup
 * if no active users exist in the database.
 * <p>
 * This class is annotated with {@code @Profile("prod")} so it does not conflict with
 * the dev profile's in-memory user store ({@code SecurityConfig.devUserDetailsService}).
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@Profile("prod")
public class UserService {

    private final UserRepository userRepository;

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
     * Seeds a default admin user on first prod startup if the users table is empty.
     * Username: admin, Password: admin (BCrypt-hashed).
     * <p>
     * This runs once per database — subsequent startups skip seeding if users already exist.
     * After first login, the admin should change the password via the admin UI.
     */
    @Bean
    public CommandLineRunner seedAdminUser(PasswordEncoder encoder) {
        return args -> {
            long userCount = userRepository.countByDeletedAtIsNull();
            if (userCount > 0) {
                log.info("User table already has {} user(s) — skipping admin seed", userCount);
                return;
            }

            User admin = User.builder()
                    .username("admin")
                    .encodedPassword(encoder.encode("admin"))
                    .email("admin@localhost")
                    .displayName("System Administrator")
                    .enabled(true)
                    .roles(List.of(UserRole.ADMIN, UserRole.CAMPAIGN_MANAGER, UserRole.AUDITOR, UserRole.CERTIFIER))
                    .build();

            userRepository.save(admin);
            log.info("Seeded default admin user (username=admin, password=admin) — please change the password after first login");
        };
    }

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
