package com.finance.wealth_service.exception;

/**
 * Base of the service's own failures. {@link GlobalExceptionHandler} picks the status code and
 * returns the message as the problem detail, so the message must be safe to show a client.
 */
public abstract class WealthException extends RuntimeException {
    protected WealthException(String message) {
        super(message);
    }

    protected WealthException(String message, Throwable cause) {
        super(message, cause);
    }
}
