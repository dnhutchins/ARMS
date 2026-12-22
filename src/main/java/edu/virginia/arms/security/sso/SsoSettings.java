package edu.virginia.arms.security.sso;

import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.enums.UserRole;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How one identity provider's assertions map onto ARMS users. Stored in the auth-source
 * connector's {@code config} JSON, so adding an option needs no migration.
 *
 * @param usernameAttribute         attribute or claim holding the ARMS username; blank means
 *                                  the protocol default (see {@link #DEFAULT_OIDC_USERNAME})
 * @param emailAttribute            attribute holding the email address, or blank
 * @param displayNameAttribute      attribute holding the display name, or blank
 * @param rolesAttribute            attribute whose values grant roles; blank leaves roles to
 *                                  ARMS administrators
 * @param roleMapping               identity-provider value to ARMS role
 * @param defaultRoles              roles every user of this provider gets
 * @param autoProvision             create an ARMS account at first sign-in
 * @param sarmIdentifierAttribute   attribute holding the id Source Systems use for the person
 * @param sarmIdentifierTemplate    or a pattern for it, with {@code {username}}
 */
public record SsoSettings(String usernameAttribute, String emailAttribute, String displayNameAttribute,
                          String rolesAttribute, Map<String, UserRole> roleMapping,
                          List<UserRole> defaultRoles, boolean autoProvision,
                          String sarmIdentifierAttribute, String sarmIdentifierTemplate) {

    /** OIDC claim used for the username when none is configured; falls back to {@code sub}. */
    public static final String DEFAULT_OIDC_USERNAME = "preferred_username";

    public static final String USERNAME_ATTRIBUTE = "usernameAttribute";
    public static final String EMAIL_ATTRIBUTE = "emailAttribute";
    public static final String DISPLAY_NAME_ATTRIBUTE = "displayNameAttribute";
    public static final String ROLES_ATTRIBUTE = "rolesAttribute";
    public static final String ROLE_MAPPING = "roleMapping";
    public static final String DEFAULT_ROLES = "defaultRoles";
    public static final String AUTO_PROVISION = "autoProvision";
    public static final String SARM_IDENTIFIER_ATTRIBUTE = "sarmIdentifierAttribute";
    public static final String SARM_IDENTIFIER_TEMPLATE = "sarmIdentifierTemplate";

    public static SsoSettings of(AuthSourceConnector connector) {
        Map<String, Object> config = connector.getConfig() != null ? connector.getConfig() : Map.of();
        List<UserRole> defaults = roles(config.get(DEFAULT_ROLES));
        return new SsoSettings(
                text(config.get(USERNAME_ATTRIBUTE)),
                text(config.get(EMAIL_ATTRIBUTE)),
                text(config.get(DISPLAY_NAME_ATTRIBUTE)),
                text(config.get(ROLES_ATTRIBUTE)),
                mapping(config.get(ROLE_MAPPING)),
                defaults.isEmpty() && !config.containsKey(DEFAULT_ROLES) ? List.of(UserRole.CERTIFIER) : defaults,
                !Boolean.FALSE.equals(config.get(AUTO_PROVISION)),
                text(config.get(SARM_IDENTIFIER_ATTRIBUTE)),
                text(config.get(SARM_IDENTIFIER_TEMPLATE)));
    }

    /**
     * Parse the form's "value = ROLE" lines. Throws on a line that is not in that form or
     * names a role ARMS does not have, so a typo is reported and not silently dropped.
     */
    public static Map<String, String> parseRoleMapping(String text) {
        Map<String, String> mapping = new LinkedHashMap<>();
        if (text == null) return mapping;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            int at = line.lastIndexOf('=');
            if (at <= 0 || at == line.length() - 1) {
                throw new IllegalArgumentException("Role mapping line is not \"value = ROLE\": " + line.trim());
            }
            String role = line.substring(at + 1).trim().toUpperCase(Locale.ROOT);
            try {
                UserRole.valueOf(role);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Unknown role \"" + role + "\" in role mapping. Use one of: "
                        + List.of(UserRole.values()));
            }
            mapping.put(line.substring(0, at).trim(), role);
        }
        return mapping;
    }

    public static String formatRoleMapping(Object stored) {
        StringBuilder text = new StringBuilder();
        mapping(stored).forEach((value, role) -> text.append(value).append(" = ").append(role).append('\n'));
        return text.toString().trim();
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static Map<String, UserRole> mapping(Object value) {
        Map<String, UserRole> mapping = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> stored) {
            stored.forEach((key, role) -> {
                UserRole parsed = role(role);
                if (key != null && parsed != null) mapping.put(key.toString(), parsed);
            });
        }
        return mapping;
    }

    private static List<UserRole> roles(Object value) {
        List<UserRole> roles = new ArrayList<>();
        if (value instanceof Iterable<?> stored) {
            for (Object entry : stored) {
                UserRole parsed = role(entry);
                if (parsed != null && !roles.contains(parsed)) roles.add(parsed);
            }
        }
        return roles;
    }

    private static UserRole role(Object value) {
        try {
            return value == null ? null : UserRole.valueOf(value.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null; // a role removed from ARMS since the mapping was saved
        }
    }
}
