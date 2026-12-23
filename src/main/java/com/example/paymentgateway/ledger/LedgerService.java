package com.example.paymentgateway.ledger;

import com.example.paymentgateway.payment.Payment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.example.paymentgateway.ledger.EntryDirection.CREDIT;
import static com.example.paymentgateway.ledger.EntryDirection.DEBIT;
import static com.example.paymentgateway.ledger.LedgerAccount.BANK_SETTLEMENT;
import static com.example.paymentgateway.ledger.LedgerAccount.MERCHANT_PAYABLE;
import static com.example.paymentgateway.ledger.LedgerAccount.PLATFORM_FEE_REVENUE;

/**
 * Double-entry bookkeeping. Every money movement is a transaction whose debits equal its credits,
 * so money can never appear or disappear: if the books don't balance, the write is rejected.
 */
@Service
public class LedgerService {

    private final LedgerEntryRepository repository;

    public LedgerService(LedgerEntryRepository repository) {
        this.repository = repository;
    }

    /**
     * Capture of ₹1000 with a 2% fee:
     *   DEBIT  BANK_SETTLEMENT       1000
     *   CREDIT MERCHANT_PAYABLE       980
     *   CREDIT PLATFORM_FEE_REVENUE    20
     */
    @Transactional(propagation = Propagation.MANDATORY) // must run inside the caller's transaction
    public void recordCapture(Payment payment) {
        UUID txId = UUID.randomUUID();
        long fee = payment.getFee();
        post(List.of(
                entry(txId, payment, BANK_SETTLEMENT, DEBIT, payment.getAmount()),
                entry(txId, payment, MERCHANT_PAYABLE, CREDIT, payment.getAmount() - fee),
                entry(txId, payment, PLATFORM_FEE_REVENUE, CREDIT, fee)));
    }

    /**
     * Refund of ₹500 (fee is not returned, as with most gateways):
     *   DEBIT  MERCHANT_PAYABLE  500
     *   CREDIT BANK_SETTLEMENT   500
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRefund(Payment payment, long refundAmount) {
        UUID txId = UUID.randomUUID();
        post(List.of(
                entry(txId, payment, MERCHANT_PAYABLE, DEBIT, refundAmount),
                entry(txId, payment, BANK_SETTLEMENT, CREDIT, refundAmount)));
    }

    /** What the platform owes the merchant right now (credits minus debits on MERCHANT_PAYABLE). */
    @Transactional(readOnly = true)
    public long merchantPayableBalance(UUID merchantId) {
        return repository.sumForAccount(merchantId, MERCHANT_PAYABLE, CREDIT)
                - repository.sumForAccount(merchantId, MERCHANT_PAYABLE, DEBIT);
    }

    /** Integrity check: across all of a merchant's entries, total debits must equal total credits. */
    @Transactional(readOnly = true)
    public boolean isBalanced(UUID merchantId) {
        return repository.sumForMerchant(merchantId, DEBIT) == repository.sumForMerchant(merchantId, CREDIT);
    }

    private void post(List<LedgerEntry> entries) {
        long debits = entries.stream().filter(e -> e.getDirection() == DEBIT).mapToLong(LedgerEntry::getAmount).sum();
        long credits = entries.stream().filter(e -> e.getDirection() == CREDIT).mapToLong(LedgerEntry::getAmount).sum();
        if (debits != credits) {
            throw new IllegalStateException("Unbalanced ledger transaction: debits=" + debits + " credits=" + credits);
        }
        // Zero-amount lines (e.g. a 0 fee) are skipped; the DB requires amount > 0.
        repository.saveAll(entries.stream().filter(e -> e.getAmount() > 0).toList());
    }

    private static LedgerEntry entry(UUID txId, Payment p, LedgerAccount account, EntryDirection dir, long amount) {
        return new LedgerEntry(txId, p.getMerchantId(), p.getId(), account, dir, amount);
    }
}
