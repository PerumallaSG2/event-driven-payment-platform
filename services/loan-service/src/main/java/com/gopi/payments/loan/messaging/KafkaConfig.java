package com.gopi.payments.loan.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Consumer error handling, as in the other services: a failing record is retried 2 more times, 500 ms apart, then
 * goes to a DLT (same partition, exception in the headers). Invalid records skip the retries. The DLT is this service's
 * own: payment-api reads the same topic, and {@code payment.events.DLT} holds what payment-api couldn't handle.
 * <p>
 * A dead-lettered outcome doesn't leave its loan payment waiting forever: the status check finds it later.
 */
@Configuration(proxyBeanMethods = false)
class KafkaConfig {

    /** Declared here too: it must exist with 3 partitions before the listener subscribes (allow.auto.create.topics). */
    @Bean
    NewTopic paymentEvents() {
        return TopicBuilder.name(PaymentEventsListener.TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic paymentEventsDlt() {
        return TopicBuilder.name(PaymentEventsListener.DLT).partitions(3).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, e) -> new TopicPartition(PaymentEventsListener.DLT, record.partition()));
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(500, 2));
        handler.addNotRetryableExceptions(InvalidMessageException.class);
        return handler;
    }
}
