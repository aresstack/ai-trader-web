package demo.domain;

/**
 * Exception for user-visible business errors (e.g. "not connected").
 * <p>
 * Intended to be handled centrally by the main window.
 */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }

    public BusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
