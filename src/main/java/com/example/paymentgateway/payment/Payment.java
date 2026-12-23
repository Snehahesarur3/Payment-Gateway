package com.example.paymentgateway.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Payment aggregate. All state changes go through methods that enforce the state machine,
 * so no code path can, for example, refund a payment that was never captured.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private long amount; // paise

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status = PaymentStatus.CREATED;

    @Column(name = "customer_reference")
    private String customerReference;

    @Column(name = "bank_reference")
    private String bankReference;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(nullable = false)
    private long fee;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Payment() {
        // for JPA
    }

    public Payment(UUID merchantId, long amount, String currency, String customerReference) {
        this.merchantId = merchantId;
        this.amount = amount;
        this.currency = currency;
        this.customerReference = customerReference;
    }

    public void authorize(String bankReference) {
        moveTo(PaymentStatus.AUTHORIZED);
        this.bankReference = bankReference;
        this.failureReason = null;
    }

    public void markPending(String reason) {
        moveTo(PaymentStatus.PENDING);
        this.failureReason = reason;
    }

    public void fail(String reason) {
        moveTo(PaymentStatus.FAILED);
        this.failureReason = reason;
    }

    public void capture(long fee) {
        moveTo(PaymentStatus.CAPTURED);
        this.fee = fee;
        this.failureReason = null;
    }

    public void refund(long refundAmount) {
        if (status != PaymentStatus.CAPTURED && status != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new InvalidPaymentStateException("Only captured payments can be refunded (status is " + status + ")");
        }
        if (refundAmount > refundableAmount()) {
            throw new IllegalArgumentException(
                    "Refund of " + refundAmount + " exceeds refundable amount " + refundableAmount());
        }
        this.refundedAmount += refundAmount;
        moveTo(refundedAmount == amount ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
    }

    public long refundableAmount() {
        return amount - refundedAmount;
    }

    public boolean isAwaitingBankOutcome() {
        return status == PaymentStatus.CREATED || status == PaymentStatus.PENDING;
    }

    private void moveTo(PaymentStatus next) {
        if (!status.canMoveTo(next)) {
            throw new InvalidPaymentStateException(status, next);
        }
        this.status = next;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public String getCustomerReference() { return customerReference; }
    public String getBankReference() { return bankReference; }
    public String getFailureReason() { return failureReason; }
    public long getFee() { return fee; }
    public long getRefundedAmount() { return refundedAmount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
