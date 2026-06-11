package edu.virginia.arms.exception;

/**
 * Thrown when a request conflicts with the current state (e.g., duplicate decision).
 */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
