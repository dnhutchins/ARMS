package edu.virginia.arms.entity.enums;

/**
 * Connector type: EMAIL, SARM_SOURCE, CERTIFIER_SOURCE, AUTH_SOURCE.
 * Used as the discriminator value on the base Connector entity.
 */
public enum ConnectorType {
    EMAIL,
    SARM_SOURCE,
    CERTIFIER_SOURCE,
    AUTH_SOURCE
}
