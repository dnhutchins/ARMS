package edu.virginia.arms.security.sso;

import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.User;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.repository.AuthSourceConnectorRepository;
import edu.virginia.arms.repository.UserRepository;
import edu.virginia.arms.security.sso.SsoLoginRejectedException.Code;
import edu.virginia.arms.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Who a provider may sign in, as whom, and with which roles. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SsoUserServiceTest {

    @Mock UserRepository users;
    @Mock AuthSourceConnectorRepository connectors;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AuditService auditService;
    @InjectMocks SsoUserService service;

    private final UUID providerId = UUID.randomUUID();
    private final Map<String, Object> config = new HashMap<>();
    private AuthSourceConnector provider;

    @BeforeEach
    void provider() {
        provider = AuthSourceConnector.builder().name("Campus IdP").config(config).build();
        provider.setId(providerId);
        provider.setStatus(Connector.Status.ACTIVE);
        provider.setActive(true);
        when(connectors.findByIdAndDeletedAtIsNull(providerId)).thenReturn(Optional.of(provider));
        when(passwordEncoder.encode(anyString())).thenReturn("{hash}");
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        when(users.findByUsernameAndDeletedAtIsNull(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void aNewPersonGetsAnAccountWithTheDefaultRole() {
        config.put(SsoSettings.EMAIL_ATTRIBUTE, "email");
        config.put(SsoSettings.DISPLAY_NAME_ATTRIBUTE, "name");

        User user = service.resolve(providerId, true, "sub-123",
                Map.of("preferred_username", "msmith", "email", "msmith@example.edu", "name", "Mary Smith"));

        assertThat(user.getUsername()).isEqualTo("msmith");
        assertThat(user.getEmail()).isEqualTo("msmith@example.edu");
        assertThat(user.getDisplayName()).isEqualTo("Mary Smith");
        assertThat(user.getRoles()).containsExactly(UserRole.CERTIFIER);
        assertThat(user.getAuthSourceId()).isEqualTo(providerId);
        assertThat(user.getSarmIdentifier()).isNull();
        verify(auditService).logCreate(any(), any(), any(), any(), any());
    }

    @Test
    void oidcFallsBackToTheSubjectAndSamlUsesTheNameId() {
        assertThat(service.resolve(providerId, true, "sub-123", Map.of()).getUsername()).isEqualTo("sub-123");
        assertThat(service.resolve(providerId, false, "nameid", Map.of("preferred_username", "ignored"))
                .getUsername()).isEqualTo("nameid");
    }

    @Test
    void aConfiguredUsernameAttributeThatIsMissingIsRefusedNotReplaced() {
        config.put(SsoSettings.USERNAME_ATTRIBUTE, "uid");
        assertRejected(Code.NO_USERNAME, true, "sub-123", Map.of("preferred_username", "msmith"));
        verify(users, never()).save(any());
    }

    @Test
    void rolesComeFromTheProviderAndAreTakenAwayWhenTheGroupIs() {
        config.put(SsoSettings.ROLES_ATTRIBUTE, "groups");
        config.put(SsoSettings.ROLE_MAPPING, Map.of("iam-admins", "ADMIN", "audit", "AUDITOR"));
        User existing = user("msmith", providerId, UserRole.CERTIFIER, UserRole.ADMIN);
        when(users.findByUsernameAndDeletedAtIsNull("msmith")).thenReturn(Optional.of(existing));

        User user = service.resolve(providerId, false, "msmith", Map.of("groups", List.of("audit", "something-else")));

        assertThat(user.getRoles()).containsExactlyInAnyOrder(UserRole.CERTIFIER, UserRole.AUDITOR);
    }

    @Test
    void withoutARolesAttributeAnAdministratorsChoicesAreKept() {
        User existing = user("msmith", providerId, UserRole.CAMPAIGN_MANAGER);
        when(users.findByUsernameAndDeletedAtIsNull("msmith")).thenReturn(Optional.of(existing));

        assertThat(service.resolve(providerId, false, "msmith", Map.of("groups", "iam-admins")).getRoles())
                .containsExactly(UserRole.CAMPAIGN_MANAGER);
    }

    @Test
    void aLocalAccountIsLinkedAtFirstSignInButALocalAdministratorIsNot() {
        User local = user("msmith", null, UserRole.AUDITOR);
        when(users.findByUsernameAndDeletedAtIsNull("msmith")).thenReturn(Optional.of(local));
        assertThat(service.resolve(providerId, false, "msmith", Map.of()).getAuthSourceId()).isEqualTo(providerId);

        when(users.findByUsernameAndDeletedAtIsNull("admin")).thenReturn(Optional.of(user("admin", null, UserRole.ADMIN)));
        assertRejected(Code.ADMIN_NOT_LINKED, false, "admin", Map.of());
    }

    @Test
    void anAccountOfAnotherProviderADisabledOneAndADeletedOneAreRefused() {
        when(users.findByUsernameAndDeletedAtIsNull("other")).thenReturn(
                Optional.of(user("other", UUID.randomUUID(), UserRole.CERTIFIER)));
        assertRejected(Code.OTHER_PROVIDER, false, "other", Map.of());

        User disabled = user("gone", providerId, UserRole.CERTIFIER);
        disabled.setEnabled(false);
        when(users.findByUsernameAndDeletedAtIsNull("gone")).thenReturn(Optional.of(disabled));
        assertRejected(Code.DISABLED, false, "gone", Map.of());

        when(users.isUsernameUsed("deleted")).thenReturn(true);
        assertRejected(Code.NO_ACCOUNT, false, "deleted", Map.of());
        verify(users, never()).save(any());
    }

    @Test
    void aProviderThatDoesNotCreateAccountsRefusesStrangers() {
        config.put(SsoSettings.AUTO_PROVISION, false);
        assertRejected(Code.NO_ACCOUNT, false, "stranger", Map.of());
    }

    @Test
    void anInactiveProviderSignsNobodyIn() {
        provider.setStatus(Connector.Status.INACTIVE);
        assertRejected(Code.PROVIDER_UNAVAILABLE, false, "msmith", Map.of());
    }

    @Test
    void theNameArmsUsesForItsOwnDecisionsCannotBeClaimed() {
        assertRejected(Code.NO_USERNAME, false, "ARMS-System", Map.of());
    }

    @Test
    void theCertifierIdentifierComesFromTheTemplateOrTheAttribute() {
        config.put(SsoSettings.SARM_IDENTIFIER_TEMPLATE, "user:{username}");
        assertThat(service.resolve(providerId, false, "msmith", Map.of()).getSarmIdentifier()).isEqualTo("user:msmith");

        config.put(SsoSettings.SARM_IDENTIFIER_ATTRIBUTE, "employeeNumber");
        assertThat(service.resolve(providerId, false, "jdoe", Map.of("employeeNumber", "E42")).getSarmIdentifier())
                .isEqualTo("E42");
    }

    @Test
    void aNewAccountNeverSharesAnotherUsersCertifierIdentifier() {
        when(users.isCertifierIdentifierTaken(any(), any())).thenReturn(true);
        assertThat(service.resolve(providerId, false, "msmith", Map.of()).getSarmIdentifier()).startsWith("unassigned:");
    }

    private void assertRejected(Code code, boolean oidc, String subject, Map<String, ?> attributes) {
        SsoLoginRejectedException rejected = catchThrowableOfType(
                () -> service.resolve(providerId, oidc, subject, attributes), SsoLoginRejectedException.class);
        assertThat(rejected).as("expected " + code).isNotNull();
        assertThat(rejected.getCode()).isEqualTo(code);
    }

    private static User user(String username, UUID authSourceId, UserRole... roles) {
        User user = User.builder().username(username).displayName(username).enabled(true)
                .roles(new ArrayList<>(List.of(roles))).authSourceId(authSourceId).build();
        user.setId(UUID.randomUUID());
        return user;
    }

    @Test
    void roleMappingTextIsParsedAndTyposAreReported() {
        assertThat(SsoSettings.parseRoleMapping("cn=admins,ou=groups = admin\n\n  audit=AUDITOR "))
                .containsEntry("cn=admins,ou=groups", "ADMIN").containsEntry("audit", "AUDITOR").hasSize(2);
        assertThatThrownBy(() -> SsoSettings.parseRoleMapping("audit = AUDITER")).hasMessageContaining("AUDITER");
        assertThatThrownBy(() -> SsoSettings.parseRoleMapping("just-a-group")).hasMessageContaining("value = ROLE");
    }
}
