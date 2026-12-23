package com.example.paymentgateway.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaRetryTopic;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationBuilder;

@Configuration
@EnableKafkaRetryTopic
public class KafkaConfig {

    @Bean
    public NewTopic paymentEventsTopic(@Value("${gateway.kafka.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    /**
     * Non-blocking webhook retries: a failed delivery moves to payment-events-retry-N topics
     * with exponential backoff (2s, 4s, 8s, 16s...), so one slow merchant never blocks others.
     * After the last attempt the message goes to payment-events-dlt (dead letter topic).
     */
    @Bean
    public RetryTopicConfiguration webhookRetryConfig(KafkaTemplate<String, String> template,
                                                      @Value("${gateway.kafka.topic}") String topic,
                                                      @Value("${gateway.webhook.max-attempts:5}") int maxAttempts,
                                                      @Value("${gateway.webhook.initial-backoff-ms:2000}") long backoffMs) {
        return RetryTopicConfigurationBuilder.newInstance()
                .includeTopic(topic)
                .maxAttempts(maxAttempts)
                .exponentialBackoff(backoffMs, 2.0, 60_000)
                .dltHandlerMethod("webhookDispatcher", "onDeadLetter")
                .create(template);
    }
}
