package edu.virginia.arms.exception;

/** A connector's target could not be reached, or did not answer as that kind of system should. */
public class ConnectorTestException extends RuntimeException {

    public ConnectorTestException(String message) {
        super(message);
    }
}
