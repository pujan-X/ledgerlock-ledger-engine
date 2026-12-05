package com.ledgerlock.exception;

public class ReversalBalanceViolationException extends RuntimeException {
    public ReversalBalanceViolationException(String message) {
        super(message);
    }
}
