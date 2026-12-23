package com.example.paymentgateway.demo;

import com.example.paymentgateway.common.Hashing;
import com.example.paymentgateway.webhook.WebhookDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pretends to be the merchant's server, so you can see the full flow locally.
 * Shows what a real merchant should do: verify the signature, de-duplicate by event id, reply 2xx fast.
 * It fails some requests on purpose (demo.webhook.failure-rate) so you can watch retries in the logs.
 */
@RestController
public class DemoWebhookReceiver {

    private static final Logger log = LoggerFactory.getLogger(DemoWebhookReceiver.class);

    private final String secret;
    private final double failureRate;
    private final Set<String> processedEventIds = ConcurrentHashMap.newKeySet();

    public DemoWebhookReceiver(@Value("${demo.webhook.secret}") String secret,
                               @Value("${demo.webhook.failure-rate:0.3}") double failureRate) {
        this.secret = secret;
        this.failureRate = failureRate;
    }

    @PostMapping("/demo/webhooks")
    public ResponseEntity<String> receive(@RequestBody String body,
                                          @RequestHeader(WebhookDispatcher.SIGNATURE_HEADER) String signature,
                                          @RequestHeader(WebhookDispatcher.EVENT_ID_HEADER) String eventId) {
        if (!Hashing.safeEquals(Hashing.hmacSha256(secret, body), signature)) {
            log.warn("[merchant] Rejected webhook {}: bad signature", eventId);
            return ResponseEntity.status(401).body("bad signature");
        }

        if (ThreadLocalRandom.current().nextDouble() < failureRate) {
            log.warn("[merchant] Simulating a server error for event {} (it will be retried)", eventId);
            return ResponseEntity.status(503).body("temporarily unavailable");
        }

        if (!processedEventIds.add(eventId)) {
            log.info("[merchant] Duplicate event {} ignored", eventId);
            return ResponseEntity.ok("duplicate");
        }

        log.info("[merchant] Received event {}: {}", eventId, body);
        return ResponseEntity.ok("ok");
    }
}
