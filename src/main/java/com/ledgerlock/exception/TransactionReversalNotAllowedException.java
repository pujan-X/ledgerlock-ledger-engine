package com.ledgerlock.exception;

public class TransactionReversalNotAllowedException extends RuntimeException {
    public TransactionReversalNotAllowedException(String message) {
        super(message);
    }
}
