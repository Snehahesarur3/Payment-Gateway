package com.example.paymentgateway.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Remembers "merchant X already sent key K for operation S, and it created resource R".
 * The (merchant_id, scope, idem_key) unique constraint guarantees only one request can win.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecord {

    public static final String SCOPE_CREATE_PAYMENT = "payment.create";
    public static final String SCOPE_CREATE_REFUND = "refund.create";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String scope;

    @Column(name = "idem_key", nullable = false)
    private String idemKey;

    @Column(name = "request_hash", nullable = false)
    private String requestHash;

    @Column(name = "resource_id", nullable = false)
    private UUID resourceId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected IdempotencyRecord() {
        // for JPA
    }

    public IdempotencyRecord(UUID merchantId, String scope, String idemKey, String requestHash, UUID resourceId) {
        this.merchantId = merchantId;
        this.scope = scope;
        this.idemKey = idemKey;
        this.requestHash = requestHash;
        this.resourceId = resourceId;
    }

    public UUID getResourceId() { return resourceId; }
    public String getRequestHash() { return requestHash; }
}
