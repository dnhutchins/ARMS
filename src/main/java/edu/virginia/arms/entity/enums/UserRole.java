package edu.virginia.arms.entity.enums;

/**
 * ARMS application roles mapped to Spring Security role names.
 * These must match the roles used in SecurityConfig authorization rules
 * and the roles extracted from JWT claims by ArmAuthenticationConverter.
 */
public enum UserRole {
    ADMIN,
    CAMPAIGN_MANAGER,
    AUDITOR,
    CERTIFIER
}
