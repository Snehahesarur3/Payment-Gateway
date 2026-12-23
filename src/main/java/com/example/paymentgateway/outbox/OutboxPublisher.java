package com.example.paymentgateway.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Polls the outbox and publishes events to Kafka. Delivery is at-least-once:
 * if the app crashes after sending but before marking an event published, it is sent again,
 * so consumers (and merchants) must de-duplicate by event id.
 */
@Component
public class OutboxPublisher {

    public static final String HEADER_MERCHANT_ID = "merchant-id";
    public static final String HEADER_EVENT_ID = "event-id";
    public static final String HEADER_EVENT_TYPE = "event-type";

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;
    private final int batchSize;

    public OutboxPublisher(OutboxEventRepository repository,
                           KafkaTemplate<String, String> kafkaTemplate,
                           @Value("${gateway.kafka.topic}") String topic,
                           @Value("${gateway.outbox.batch-size:100}") int batchSize) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${gateway.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> batch = repository.lockUnpublishedBatch(batchSize);

        for (OutboxEvent event : batch) {
            // Key = paymentId, so all events of one payment land on the same partition, in order.
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, event.getAggregateId().toString(), event.toEnvelopeJson());
            record.headers()
                    .add(HEADER_MERCHANT_ID, bytes(event.getMerchantId().toString()))
                    .add(HEADER_EVENT_ID, bytes(event.getId().toString()))
                    .add(HEADER_EVENT_TYPE, bytes(event.getEventType()));
            try {
                kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
                event.markPublished();
            } catch (Exception e) {
                // Stop here to keep ordering; the rest of the batch is retried on the next poll.
                log.warn("Kafka publish failed for outbox event {}: {}", event.getId(), e.getMessage());
                break;
            }
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
