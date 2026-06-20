package edu.virginia.arms.entity.enums;

/**
 * Policy for remediation actions when certifiers don't respond or give negative decisions.
 */
public enum RemediationPolicy {
    /** No remediation action */
    NONE,
    /** Send remediation action to source system */
    REMEDIATE,
    /** Escalate to manager */
    ESCALATE,
    /** Revoke access */
    REVOKE
}
