package com.example.paymentgateway.outbox;

import com.example.paymentgateway.payment.Payment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional outbox: the event row is written in the SAME database transaction as the payment change.
 * Either both are saved or neither is, so we never send a webhook for a change that rolled back,
 * and never lose an event for a change that committed (the "dual write" problem).
 */
@Service
public class OutboxService {

    private final OutboxEventRepository repository;

    public OutboxService(OutboxEventRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentEvent(Payment p, String eventType) {
        // All values are UUIDs, numbers, enum names or ISO timestamps, so no escaping is needed.
        String payload = """
                {"paymentId":"%s","status":"%s","amount":%d,"currency":"%s","fee":%d,"refundedAmount":%d,"bankReference":%s}"""
                .formatted(p.getId(), p.getStatus(), p.getAmount(), p.getCurrency(), p.getFee(),
                        p.getRefundedAmount(),
                        p.getBankReference() == null ? "null" : "\"" + p.getBankReference() + "\"");
        repository.save(new OutboxEvent(p.getId(), p.getMerchantId(), eventType, payload));
    }
}
