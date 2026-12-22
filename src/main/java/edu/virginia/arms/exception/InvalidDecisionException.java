package edu.virginia.arms.exception;

/** The submitted value is not one the Source System declared for the item (§3.3.1). */
public class InvalidDecisionException extends IllegalArgumentException {
    public InvalidDecisionException(String message) {
        super(message);
    }
}
