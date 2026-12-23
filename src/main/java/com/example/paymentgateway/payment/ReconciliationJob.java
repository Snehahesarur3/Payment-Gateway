package com.example.paymentgateway.payment;

import com.example.paymentgateway.bank.BankClient;
import com.example.paymentgateway.bank.BankResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/**
 * Answers the interview question "the bank timed out but the money was deducted - what now?"
 *
 * Payments stuck in PENDING (bank timed out) or CREATED (app crashed before calling the bank)
 * are checked against the bank's own records:
 *   - bank approved  -> AUTHORIZED (the customer's money is accounted for, merchant gets a webhook)
 *   - bank declined  -> FAILED
 *   - bank never saw it -> FAILED (safe: no money moved)
 *
 * Phase 2: with several app instances, add ShedLock so only one instance runs this at a time.
 */
@Component
public class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final BankClient bankClient;
    private final TransactionTemplate tx;
    private final Duration stuckAfter;

    public ReconciliationJob(PaymentRepository paymentRepository,
                             PaymentService paymentService,
                             BankClient bankClient,
                             TransactionTemplate tx,
                             @Value("${gateway.reconciliation.stuck-after-seconds:30}") long stuckAfterSeconds) {
        this.paymentRepository = paymentRepository;
        this.paymentService = paymentService;
        this.bankClient = bankClient;
        this.tx = tx;
        this.stuckAfter = Duration.ofSeconds(stuckAfterSeconds);
    }

    @Scheduled(fixedDelayString = "${gateway.reconciliation.interval-ms:15000}")
    public void reconcile() {
        List<Payment> stuck = paymentRepository.findTop50ByStatusInAndUpdatedAtBefore(
                EnumSet.of(PaymentStatus.CREATED, PaymentStatus.PENDING), Instant.now().minus(stuckAfter));

        for (Payment candidate : stuck) {
            try {
                // Bank call happens outside the DB transaction.
                Optional<BankResult> bankStatus = bankClient.checkStatus(candidate.getId());
                tx.executeWithoutResult(s -> resolve(candidate, bankStatus));
            } catch (Exception e) {
                log.warn("Reconciliation failed for payment {}, will retry: {}", candidate.getId(), e.getMessage());
            }
        }
    }

    private void resolve(Payment candidate, Optional<BankResult> bankStatus) {
        Payment p = paymentRepository.lockById(candidate.getId()).orElseThrow();
        if (!p.isAwaitingBankOutcome()) {
            return; // resolved by someone else in the meantime
        }
        BankResult result = bankStatus.orElse(BankResult.declined("Payment never reached the bank"));
        paymentService.applyBankResult(p, result);
        log.info("Reconciled payment {} -> {}", p.getId(), p.getStatus());
    }
}
