package org.bank.notification.delivery;

/** A delivery failed. {@code retryable} tells the worker whether trying again can help (false for e.g. a bad address). */
public class DeliveryException extends RuntimeException {

    private final boolean retryable;

    public DeliveryException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
