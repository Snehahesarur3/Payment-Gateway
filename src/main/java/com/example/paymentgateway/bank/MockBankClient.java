package com.example.paymentgateway.bank;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simulated bank. The token decides what happens:
 * <ul>
 *   <li>tok_success  – approved</li>
 *   <li>tok_declined – declined (insufficient funds)</li>
 *   <li>tok_timeout  – the bank APPROVES and deducts money, but the response never reaches us.
 *                      This is the classic "money deducted, payment shows failed" problem.</li>
 *   <li>tok_lost     – the request never reaches the bank; nothing is deducted.</li>
 * </ul>
 * The bank's own records live in memory, so they reset when the app restarts.
 */
@Component
public class MockBankClient implements BankClient {

    private static final Logger log = LoggerFactory.getLogger(MockBankClient.class);

    private final Map<UUID, BankResult> bankRecords = new ConcurrentHashMap<>();

    @Override
    public BankResult authorize(UUID paymentId, long amount, String paymentToken) {
        // Bank-side idempotency: a repeated request for the same payment returns the original result.
        BankResult previous = bankRecords.get(paymentId);
        if (previous != null) {
            return previous;
        }

        simulateLatency();

        return switch (paymentToken) {
            case "tok_success" -> record(paymentId, BankResult.approved(newBankReference()));
            case "tok_declined" -> record(paymentId, BankResult.declined("Insufficient funds"));
            case "tok_timeout" -> {
                record(paymentId, BankResult.approved(newBankReference()));
                log.warn("[mock-bank] Approved payment {} but the response is 'lost' (timeout)", paymentId);
                throw new BankTimeoutException("Bank did not respond in time");
            }
            case "tok_lost" -> throw new BankTimeoutException("Bank unreachable");
            default -> record(paymentId, BankResult.declined("Invalid payment token"));
        };
    }

    @Override
    public Optional<BankResult> checkStatus(UUID paymentId) {
        return Optional.ofNullable(bankRecords.get(paymentId));
    }

    private BankResult record(UUID paymentId, BankResult result) {
        bankRecords.put(paymentId, result);
        return result;
    }

    private static String newBankReference() {
        return "BANK" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private static void simulateLatency() {
        try {
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
