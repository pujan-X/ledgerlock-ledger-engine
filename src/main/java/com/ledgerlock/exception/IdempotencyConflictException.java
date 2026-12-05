package com.ledgerlock.exception;

public class IdempotencyConflictException extends RuntimeException {

    private final long retryAfterSeconds;

    public IdempotencyConflictException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
