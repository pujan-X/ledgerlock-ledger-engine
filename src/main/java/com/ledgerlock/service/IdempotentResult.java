package com.ledgerlock.service;

public record IdempotentResult<T>(
        T body,
        boolean replayed
) {
    public static <T> IdempotentResult<T> created(T body) {
        return new IdempotentResult<>(body, false);
    }

    public static <T> IdempotentResult<T> replayed(T body) {
        return new IdempotentResult<>(body, true);
    }
}
