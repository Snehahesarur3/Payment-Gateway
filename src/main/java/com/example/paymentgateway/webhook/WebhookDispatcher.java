package com.example.paymentgateway.webhook;

import com.example.paymentgateway.common.Hashing;
import com.example.paymentgateway.merchant.Merchant;
import com.example.paymentgateway.merchant.MerchantRepository;
import com.example.paymentgateway.outbox.OutboxPublisher;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * Consumes payment events and POSTs them to the merchant's webhook URL, signed with HMAC-SHA256.
 * Any exception (timeout, non-2xx) makes Spring Kafka move the message to a retry topic
 * (see KafkaConfig); after the last attempt it ends up in the dead letter topic.
 */
@Component("webhookDispatcher")
public class WebhookDispatcher {

    public static final String SIGNATURE_HEADER = "X-Gateway-Signature";
    public static final String EVENT_ID_HEADER = "X-Gateway-Event-Id";

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);

    private final MerchantRepository merchantRepository;
    private final RestClient restClient;

    public WebhookDispatcher(MerchantRepository merchantRepository,
                             @Value("${gateway.webhook.timeout-ms:5000}") long timeoutMs) {
        this.merchantRepository = merchantRepository;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @KafkaListener(topics = "${gateway.kafka.topic}", groupId = "webhook-dispatcher")
    public void onEvent(ConsumerRecord<String, String> record) {
        UUID merchantId = UUID.fromString(header(record, OutboxPublisher.HEADER_MERCHANT_ID));
        String eventId = header(record, OutboxPublisher.HEADER_EVENT_ID);

        Merchant merchant = merchantRepository.findById(merchantId).orElse(null);
        if (merchant == null || merchant.getWebhookUrl() == null || merchant.getWebhookUrl().isBlank()) {
            log.info("No webhook configured for merchant {}, skipping event {}", merchantId, eventId);
            return;
        }

        String body = record.value();
        String signature = Hashing.hmacSha256(merchant.getWebhookSecret(), body);

        // retrieve() throws on 4xx/5xx, which triggers a retry.
        restClient.post()
                .uri(merchant.getWebhookUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .header(SIGNATURE_HEADER, signature)
                .header(EVENT_ID_HEADER, eventId)
                .body(body)
                .retrieve()
                .toBodilessEntity();

        log.info("Webhook delivered: event={} type={} merchant={} topic={}",
                eventId, header(record, OutboxPublisher.HEADER_EVENT_TYPE), merchantId, record.topic());
    }

    /** Called once all retries are used up. Phase 2: save to a table and add a "replay" API. */
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        log.error("Webhook permanently failed after all retries: event={} merchant={}",
                header(record, OutboxPublisher.HEADER_EVENT_ID), header(record, OutboxPublisher.HEADER_MERCHANT_ID));
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
