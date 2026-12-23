package com.example.paymentgateway.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEvent() {
        // for JPA
    }

    OutboxEvent(UUID aggregateId, UUID merchantId, String eventType, String payload) {
        this.aggregateId = aggregateId;
        this.merchantId = merchantId;
        this.eventType = eventType;
        this.payload = payload;
    }

    /** The webhook body merchants receive. */
    public String toEnvelopeJson() {
        return """
                {"id":"%s","type":"%s","createdAt":"%s","data":%s}"""
                .formatted(id, eventType, createdAt, payload);
    }

    void markPublished() {
        this.publishedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getAggregateId() { return aggregateId; }
    public UUID getMerchantId() { return merchantId; }
    public String getEventType() { return eventType; }
}
