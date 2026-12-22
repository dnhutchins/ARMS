package edu.virginia.arms.security.sso;

/**
 * The identity provider vouched for the person, but ARMS will not sign them in.
 * {@link #getCode()} is shown on the login page as a fixed message; the detail goes to the log.
 */
public class SsoLoginRejectedException extends RuntimeException {

    public enum Code { NO_USERNAME, NO_ACCOUNT, DISABLED, OTHER_PROVIDER, ADMIN_NOT_LINKED, PROVIDER_UNAVAILABLE }

    private final Code code;

    public SsoLoginRejectedException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
