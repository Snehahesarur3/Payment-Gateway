package com.example.paymentgateway.payment;

import com.example.paymentgateway.bank.BankClient;
import com.example.paymentgateway.bank.BankResult;
import com.example.paymentgateway.bank.BankTimeoutException;
import com.example.paymentgateway.common.Hashing;
import com.example.paymentgateway.common.NotFoundException;
import com.example.paymentgateway.idempotency.IdempotencyConflictException;
import com.example.paymentgateway.idempotency.IdempotencyRecord;
import com.example.paymentgateway.idempotency.IdempotencyRecordRepository;
import com.example.paymentgateway.idempotency.IdempotentResult;
import com.example.paymentgateway.ledger.LedgerService;
import com.example.paymentgateway.merchant.Merchant;
import com.example.paymentgateway.outbox.OutboxService;
import com.example.paymentgateway.payment.PaymentDtos.CreatePaymentRequest;
import com.example.paymentgateway.payment.PaymentDtos.PaymentResponse;
import com.example.paymentgateway.payment.PaymentDtos.RefundRequest;
import com.example.paymentgateway.payment.PaymentDtos.RefundResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

import static com.example.paymentgateway.idempotency.IdempotencyRecord.SCOPE_CREATE_PAYMENT;
import static com.example.paymentgateway.idempotency.IdempotencyRecord.SCOPE_CREATE_REFUND;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final IdempotencyRecordRepository idempotencyRepository;
    private final LedgerService ledgerService;
    private final OutboxService outboxService;
    private final BankClient bankClient;
    private final TransactionTemplate tx;
    private final long feeBps;

    public PaymentService(PaymentRepository paymentRepository,
                          RefundRepository refundRepository,
                          IdempotencyRecordRepository idempotencyRepository,
                          LedgerService ledgerService,
                          OutboxService outboxService,
                          BankClient bankClient,
                          TransactionTemplate tx,
                          @Value("${gateway.fee-bps:200}") long feeBps) {
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.ledgerService = ledgerService;
        this.outboxService = outboxService;
        this.bankClient = bankClient;
        this.tx = tx;
        this.feeBps = feeBps;
    }

    // ---------------------------------------------------------------- create + authorize

    /**
     * 1. Short DB transaction: insert payment (CREATED) + idempotency record.
     * 2. Call the bank OUTSIDE any transaction (never hold DB locks/connections during a network call).
     * 3. Short DB transaction: apply the bank's answer + write an outbox event.
     */
    public IdempotentResult<PaymentResponse> create(Merchant merchant, String idempotencyKey, CreatePaymentRequest req) {
        validateKey(idempotencyKey);
        String requestHash = Hashing.sha256(req.fingerprint());

        Optional<IdempotentResult<PaymentResponse>> replay = replayPayment(merchant, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }

        Payment payment;
        try {
            payment = tx.execute(status -> {
                Payment p = paymentRepository.save(
                        new Payment(merchant.getId(), req.amount(), req.currency(), req.customerReference()));
                idempotencyRepository.saveAndFlush(new IdempotencyRecord(
                        merchant.getId(), SCOPE_CREATE_PAYMENT, idempotencyKey, requestHash, p.getId()));
                return p;
            });
        } catch (DataIntegrityViolationException duplicateKey) {
            // Two requests with the same key arrived at the same moment; the other one won.
            return replayPayment(merchant, idempotencyKey, requestHash).orElseThrow(() -> duplicateKey);
        }

        authorizeWithBank(payment.getId(), req.amount(), req.paymentToken());

        Payment latest = paymentRepository.findById(payment.getId()).orElseThrow();
        return IdempotentResult.fresh(PaymentResponse.from(latest));
    }

    private void authorizeWithBank(UUID paymentId, long amount, String paymentToken) {
        BankResult result;
        try {
            result = bankClient.authorize(paymentId, amount, paymentToken);
        } catch (BankTimeoutException e) {
            result = null; // outcome unknown
        }

        BankResult bankResult = result;
        tx.executeWithoutResult(status -> {
            Payment p = paymentRepository.lockById(paymentId).orElseThrow();
            if (p.getStatus() != PaymentStatus.CREATED) {
                return; // reconciliation already handled it
            }
            if (bankResult == null) {
                // NOT failed: the bank may have taken the money. Reconciliation will find out.
                p.markPending("Awaiting bank confirmation");
                log.warn("Payment {} is PENDING after a bank timeout", paymentId);
            } else {
                applyBankResult(p, bankResult);
            }
        });
    }

    /** Shared by the live flow and by reconciliation. Must be called inside a transaction. */
    public void applyBankResult(Payment p, BankResult result) {
        if (result.approved()) {
            p.authorize(result.bankReference());
            outboxService.paymentEvent(p, "payment.authorized");
        } else {
            p.fail(result.declineReason());
            outboxService.paymentEvent(p, "payment.failed");
        }
    }

    private Optional<IdempotentResult<PaymentResponse>> replayPayment(Merchant merchant, String key, String hash) {
        return idempotencyRepository.findByMerchantIdAndScopeAndIdemKey(merchant.getId(), SCOPE_CREATE_PAYMENT, key)
                .map(record -> {
                    if (!record.getRequestHash().equals(hash)) {
                        throw new IdempotencyConflictException();
                    }
                    Payment p = paymentRepository.findById(record.getResourceId()).orElseThrow();
                    return IdempotentResult.replay(PaymentResponse.from(p));
                });
    }

    // ---------------------------------------------------------------- read

    @Transactional(readOnly = true)
    public PaymentResponse get(Merchant merchant, UUID paymentId) {
        return PaymentResponse.from(findOwned(merchant, paymentId));
    }

    // ---------------------------------------------------------------- capture

    /** Capture is naturally idempotent: capturing an already-captured payment just returns it. */
    @Transactional
    public PaymentResponse capture(Merchant merchant, UUID paymentId) {
        Payment p = paymentRepository.lockByIdAndMerchantId(paymentId, merchant.getId())
                .orElseThrow(() -> notFound(paymentId));

        if (p.getStatus() == PaymentStatus.CAPTURED) {
            return PaymentResponse.from(p);
        }

        p.capture(calculateFee(p.getAmount()));
        ledgerService.recordCapture(p);
        outboxService.paymentEvent(p, "payment.captured");
        return PaymentResponse.from(p);
    }

    // ---------------------------------------------------------------- refund

    public IdempotentResult<RefundResponse> refund(Merchant merchant, UUID paymentId, String idempotencyKey,
                                                   RefundRequest req) {
        validateKey(idempotencyKey);
        String requestHash = Hashing.sha256(paymentId + "|" + req.amount());

        Optional<IdempotentResult<RefundResponse>> replay = replayRefund(merchant, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }

        try {
            RefundResponse response = tx.execute(status -> {
                // Row lock: two refunds on the same payment run one after the other, never together,
                // so they can't both pass the "enough refundable amount left" check.
                Payment p = paymentRepository.lockByIdAndMerchantId(paymentId, merchant.getId())
                        .orElseThrow(() -> notFound(paymentId));

                // Re-check under the lock: a concurrent request with the same key may have just committed.
                if (idempotencyRepository.findByMerchantIdAndScopeAndIdemKey(
                        merchant.getId(), SCOPE_CREATE_REFUND, idempotencyKey).isPresent()) {
                    return null;
                }

                p.refund(req.amount());
                Refund refund = refundRepository.save(new Refund(p.getId(), merchant.getId(), req.amount()));
                idempotencyRepository.saveAndFlush(new IdempotencyRecord(
                        merchant.getId(), SCOPE_CREATE_REFUND, idempotencyKey, requestHash, refund.getId()));
                ledgerService.recordRefund(p, req.amount());
                outboxService.paymentEvent(p, "payment.refunded");
                return RefundResponse.from(refund, p);
            });
            if (response == null) {
                return replayRefund(merchant, idempotencyKey, requestHash).orElseThrow();
            }
            return IdempotentResult.fresh(response);
        } catch (DataIntegrityViolationException duplicateKey) {
            return replayRefund(merchant, idempotencyKey, requestHash).orElseThrow(() -> duplicateKey);
        }
    }

    private Optional<IdempotentResult<RefundResponse>> replayRefund(Merchant merchant, String key, String hash) {
        return idempotencyRepository.findByMerchantIdAndScopeAndIdemKey(merchant.getId(), SCOPE_CREATE_REFUND, key)
                .map(record -> {
                    if (!record.getRequestHash().equals(hash)) {
                        throw new IdempotencyConflictException();
                    }
                    Refund r = refundRepository.findById(record.getResourceId()).orElseThrow();
                    Payment p = paymentRepository.findById(r.getPaymentId()).orElseThrow();
                    return IdempotentResult.replay(RefundResponse.from(r, p));
                });
    }

    // ---------------------------------------------------------------- helpers

    long calculateFee(long amount) {
        return (amount * feeBps + 5_000) / 10_000; // basis points, rounded half-up
    }

    private Payment findOwned(Merchant merchant, UUID paymentId) {
        return paymentRepository.findByIdAndMerchantId(paymentId, merchant.getId())
                .orElseThrow(() -> notFound(paymentId));
    }

    private static NotFoundException notFound(UUID paymentId) {
        return new NotFoundException("Payment not found: " + paymentId);
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() > 64) {
            throw new IllegalArgumentException("Idempotency-Key header is required (max 64 characters)");
        }
    }
}
