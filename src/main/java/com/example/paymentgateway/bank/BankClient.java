package com.example.paymentgateway.bank;

import java.util.Optional;
import java.util.UUID;

/**
 * Port to the acquiring bank / card network. The rest of the app depends only on this interface,
 * so the mock can be swapped for a real bank adapter without touching payment logic.
 */
public interface BankClient {

    /**
     * Asks the bank to authorize (block) money on the customer's card.
     * We pass our paymentId as the bank's idempotency reference, so asking twice never deducts twice.
     *
     * @throws BankTimeoutException when we don't hear back in time. The outcome is then UNKNOWN:
     *                              the money may or may not have been deducted.
     */
    BankResult authorize(UUID paymentId, long amount, String paymentToken);

    /** Status enquiry, used by reconciliation. Empty means the bank never received the request. */
    Optional<BankResult> checkStatus(UUID paymentId);
}
