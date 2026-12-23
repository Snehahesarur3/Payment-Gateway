package com.example.paymentgateway.payment;

import java.util.Set;

/**
 * Payment state machine.
 *
 *   CREATED ──> AUTHORIZED ──> CAPTURED ──> PARTIALLY_REFUNDED ──> REFUNDED
 *      │            ▲              └──────────────────────────────────▲
 *      ├──> PENDING ┤  (bank timed out: outcome unknown, reconciliation decides)
 *      │            ▼
 *      └──────> FAILED
 */
public enum PaymentStatus {
    CREATED,
    PENDING,
    AUTHORIZED,
    CAPTURED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    FAILED;

    public Set<PaymentStatus> allowedNext() {
        return switch (this) {
            case CREATED -> Set.of(AUTHORIZED, FAILED, PENDING);
            case PENDING -> Set.of(AUTHORIZED, FAILED);
            case AUTHORIZED -> Set.of(CAPTURED);
            case CAPTURED -> Set.of(PARTIALLY_REFUNDED, REFUNDED);
            case PARTIALLY_REFUNDED -> Set.of(PARTIALLY_REFUNDED, REFUNDED);
            case REFUNDED, FAILED -> Set.of();
        };
    }

    public boolean canMoveTo(PaymentStatus next) {
        return allowedNext().contains(next);
    }
}
