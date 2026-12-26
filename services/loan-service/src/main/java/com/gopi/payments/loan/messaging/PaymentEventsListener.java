package com.gopi.payments.loan.messaging;

import com.gopi.payments.loan.service.SettlementService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Reads the outcomes on {@code payment.events}. The topic carries every payment on the platform; which ones belong to
 * a loan is decided by {@link SettlementService}. Anything unparseable is an {@link InvalidMessageException} (DLT).
 */
@Component
public class PaymentEventsListener {

    public static final String TOPIC = "payment.events";
    public static final String DLT = "payment.events.loan-service.DLT";

    private static final String EVENT_ID_HEADER = "event-id";
    private static final String EVENT_TYPE_HEADER = "event-type";

    /** The value of PaymentCompleted and PaymentFailed ({@code reason} only on the latter). */
    record Payload(UUID paymentId, String reason) {}

    private final SettlementService settlement;
    private final ObjectMapper objectMapper;

    public PaymentEventsListener(SettlementService settlement, ObjectMapper objectMapper) {
        this.settlement = settlement;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = TOPIC, groupId = "loan-service")
    public void on(ConsumerRecord<String, String> record) {
        String type = header(record, EVENT_TYPE_HEADER);
        switch (type) {
            case "FraudChecked" -> { }   // not an outcome yet
            case "PaymentCompleted" ->
                    settlement.on(eventId(record), Outcome.completed(payload(record, type).paymentId()));
            case "PaymentFailed" -> {
                Payload failed = payload(record, type);
                settlement.on(eventId(record), Outcome.failed(failed.paymentId(), failed.reason()));
            }
            default -> throw new InvalidMessageException("unknown event-type " + type, null);
        }
    }

    private Payload payload(ConsumerRecord<String, String> record, String type) {
        Payload payload;
        try {
            payload = objectMapper.readValue(record.value(), Payload.class);
        } catch (JacksonException e) {
            throw new InvalidMessageException("unparseable " + type + ": " + e.getOriginalMessage(), e);
        }
        if (payload == null || payload.paymentId() == null) {
            throw new InvalidMessageException(type + " without paymentId", null);
        }
        return payload;
    }

    private static UUID eventId(ConsumerRecord<String, String> record) {
        String value = header(record, EVENT_ID_HEADER);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidMessageException("event-id is not a UUID: " + value, e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            throw new InvalidMessageException("missing header " + name, null);
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
