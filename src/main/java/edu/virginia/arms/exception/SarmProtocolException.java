package edu.virginia.arms.exception;

/**
 * A Source System did not give a usable SARM answer: it was unreachable, returned an error,
 * or returned a body that is not a recognizable SARM message (§10).
 */
public class SarmProtocolException extends RuntimeException {
    public SarmProtocolException(String message) {
        super(message);
    }

    public SarmProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}
