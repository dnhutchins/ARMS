package edu.virginia.arms.exception;

/**
 * Thrown when notifying the Source System of a decision (SARM §5) does NOT
 * succeed in a way that confirms the submission.
 *
 * <p>Per the ARMS decision architecture, a certifier decision is only recorded
 * locally once the Source System acknowledges it in a spec-conformant way
 * (§5.4: 201 recorded, 200 idempotent replay, or 202 accepted-async). Any
 * negative response (409 conflict, 400 undeclared value, other non-2xx) or a
 * transport/infrastructure error MUST prevent the local decision from being
 * recorded and MUST surface to the certifier so they can retry the send.</p>
 *
 * <p>This is intentionally the opposite of the earlier fail-soft behaviour:
 * the Source System is the system of record for whether the decision was
 * accepted, so the local decision is not persisted until confirmation.</p>
 */
public class DecisionNotificationException extends RuntimeException {

    /** HTTP status returned by the Source System, or 0 for a transport error. */
    private final int sourceStatus;

    public DecisionNotificationException(String message, int sourceStatus) {
        super(message);
        this.sourceStatus = sourceStatus;
    }

    public DecisionNotificationException(String message, int sourceStatus, Throwable cause) {
        super(message, cause);
        this.sourceStatus = sourceStatus;
    }

    public int getSourceStatus() {
        return sourceStatus;
    }
}
