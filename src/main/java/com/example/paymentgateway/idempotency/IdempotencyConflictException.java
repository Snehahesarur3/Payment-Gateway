package com.example.paymentgateway.idempotency;

/** The same Idempotency-Key was reused with a different request body. */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("This Idempotency-Key was already used with a different request. Use a new key for a new request.");
    }
}
