package com.example.paymentgateway.payment;

import com.example.paymentgateway.idempotency.IdempotentResult;
import com.example.paymentgateway.merchant.ApiKeyAuthFilter;
import com.example.paymentgateway.merchant.Merchant;
import com.example.paymentgateway.payment.PaymentDtos.CreatePaymentRequest;
import com.example.paymentgateway.payment.PaymentDtos.PaymentResponse;
import com.example.paymentgateway.payment.PaymentDtos.RefundRequest;
import com.example.paymentgateway.payment.PaymentDtos.RefundResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/payments")
public class PaymentController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> create(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ATTRIBUTE) Merchant merchant,
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        return toResponse(paymentService.create(merchant, idempotencyKey, request));
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@RequestAttribute(ApiKeyAuthFilter.MERCHANT_ATTRIBUTE) Merchant merchant,
                               @PathVariable UUID id) {
        return paymentService.get(merchant, id);
    }

    @PostMapping("/{id}/capture")
    public PaymentResponse capture(@RequestAttribute(ApiKeyAuthFilter.MERCHANT_ATTRIBUTE) Merchant merchant,
                                   @PathVariable UUID id) {
        return paymentService.capture(merchant, id);
    }

    @PostMapping("/{id}/refunds")
    public ResponseEntity<RefundResponse> refund(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id,
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody RefundRequest request) {
        return toResponse(paymentService.refund(merchant, id, idempotencyKey, request));
    }

    /** 201 for a new resource; 200 + Idempotent-Replayed header when returning an earlier result. */
    private static <T> ResponseEntity<T> toResponse(IdempotentResult<T> result) {
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(result.body());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.body());
    }
}
