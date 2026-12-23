package com.example.paymentgateway.payment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request and response bodies for the payments API. Amounts are in paise (₹1 = 100). */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(
            @NotNull @Min(value = 100, message = "Minimum amount is 100 paise (₹1)")
            @Max(value = 100_000_000_00L, message = "Amount too large")
            Long amount,

            @NotBlank @Pattern(regexp = "INR", message = "Only INR is supported for now")
            String currency,

            @Size(max = 64)
            String customerReference,

            /* Mock card token. Try: tok_success, tok_declined, tok_timeout, tok_lost */
            @NotBlank @Size(max = 64)
            String paymentToken) {

        /** Fields that define "the same request" for idempotency checks. */
        String fingerprint() {
            return amount + "|" + currency + "|" + customerReference + "|" + paymentToken;
        }
    }

    public record PaymentResponse(
            UUID id,
            long amount,
            String currency,
            PaymentStatus status,
            long fee,
            long refundedAmount,
            String customerReference,
            String bankReference,
            String failureReason,
            Instant createdAt,
            Instant updatedAt) {

        public static PaymentResponse from(Payment p) {
            return new PaymentResponse(p.getId(), p.getAmount(), p.getCurrency(), p.getStatus(), p.getFee(),
                    p.getRefundedAmount(), p.getCustomerReference(), p.getBankReference(), p.getFailureReason(),
                    p.getCreatedAt(), p.getUpdatedAt());
        }
    }

    public record RefundRequest(@NotNull @Min(1) Long amount) {
    }

    public record RefundResponse(UUID id, UUID paymentId, long amount, PaymentStatus paymentStatus,
                                 long paymentRefundedAmount, Instant createdAt) {

        public static RefundResponse from(Refund r, Payment p) {
            return new RefundResponse(r.getId(), p.getId(), r.getAmount(), p.getStatus(),
                    p.getRefundedAmount(), r.getCreatedAt());
        }
    }
}
