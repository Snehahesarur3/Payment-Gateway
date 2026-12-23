package com.example.paymentgateway.idempotency;

/** A response plus whether it was a replay of an earlier request with the same Idempotency-Key. */
public record IdempotentResult<T>(T body, boolean replayed) {

    public static <T> IdempotentResult<T> fresh(T body) {
        return new IdempotentResult<>(body, false);
    }

    public static <T> IdempotentResult<T> replay(T body) {
        return new IdempotentResult<>(body, true);
    }
}
