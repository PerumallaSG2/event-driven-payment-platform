package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;

import com.gopi.payments.loan.messaging.PaymentEventsListener;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Outcomes credit the loan once, whatever order, number or way they arrive in. */
class SettlementIntegrationTest extends LoanTestSupport {

    /** Payments 1 and 2 of the worked example in docs/loan-service.md. */
    @Test
    void aLatePaymentIsStoredAsFeeInterestAndPrincipal() {
        String loan = createLoan();
        clock.advance(Duration.ofDays(31));   // 2027-01-31
        payAndComplete(loan, "2052.27");
        clock.advance(Duration.ofDays(43));   // 2027-03-15, instalment 2 is past its grace period
        UUID late = payAndComplete(loan, "2000.00");

        JsonNode payment = payment(loan, late);
        assertThat(payment.get("effectiveDate").asString()).isEqualTo("2027-03-15");
        assertAmount(payment.get("allocation").get("fees"), "102.61");
        assertAmount(payment.get("allocation").get("interest"), "106.45");
        assertAmount(payment.get("allocation").get("principal"), "1790.94");
        JsonNode after = loan(loan);
        assertAmount(after.get("balance").get("payoff"), "8248.52");
        assertAmount(after.get("totalPaid"), "4052.27");
        assertThat(after.get("paymentInFlight").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM late_fees WHERE loan_id = ? AND instalment = 2",
                Integer.class, UUID.fromString(loan))).isEqualTo(1);
    }

    @Test
    void aFailedPaymentLeavesTheLoanAsItWasAndAnotherCanBeMade() {
        String loan = createLoan();
        JsonNode before = loan(loan);
        UUID payment = accepted(pay(loan, "2052.27"));
        assertThat(loan(loan).get("paymentInFlight").asString()).isEqualTo(payment.toString());
        submitter.runOnce();

        fail(payment, "INSUFFICIENT_FUNDS");

        await(() -> "FAILED".equals(status(payment)));
        assertThat(payment(loan, payment).get("failureReason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(payment(loan, payment).get("allocation").isNull()).isTrue();
        assertThat(loan(loan)).isEqualTo(before);
        payAndComplete(loan, "100.00");
        assertAmount(loan(loan).get("balance").get("principal"), "11900.00");
    }

    @Test
    void redeliveredAndLateOutcomesChangeNothing() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        submitter.runOnce();
        UUID id = PAYMENT_API.idFor(payment);
        UUID eventId = UUID.randomUUID();
        String completed = "{\"paymentId\":\"" + id + "\"}";

        event(eventId, id, "PaymentCompleted", completed);
        event(eventId, id, "PaymentCompleted", completed);
        event(UUID.randomUUID(), id, "PaymentCompleted", completed);   // same outcome, new event
        UUID last = UUID.randomUUID();
        event(last, id, "PaymentFailed", "{\"paymentId\":\"" + id + "\",\"reason\":\"HOLD_TIMEOUT\"}");

        // Same key, same partition: once the last event is in the inbox, all four were handled.
        await(() -> inboxed(last));
        assertThat(status(payment)).isEqualTo("COMPLETED");
        assertAmount(loan(loan).get("balance").get("principal"), "11900.00");
        assertAmount(loan(loan).get("totalPaid"), "100.00");
    }

    /** The saga can be faster than payment-api's HTTP response, or the app dies before storing it. */
    @Test
    void anOutcomeThatArrivesBeforeTheHttpResponseIsAppliedWithIt() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        UUID id = PAYMENT_API.idFor(payment);
        UUID eventId = UUID.randomUUID();

        event(eventId, id, "PaymentCompleted", "{\"paymentId\":\"" + id + "\"}");
        await(() -> inboxed(eventId));
        assertThat(status(payment)).isEqualTo("PENDING");

        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("COMPLETED");
        assertAmount(loan(loan).get("balance").get("principal"), "11900.00");
    }

    @Test
    void otherPaymentsAndOtherEventsAreIgnored() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        submitter.runOnce();
        UUID ours = PAYMENT_API.idFor(payment);
        UUID foreign = UUID.randomUUID();
        UUID foreignEvent = UUID.randomUUID();
        try (KafkaConsumer<String, String> dlt = dlt()) {
            event(UUID.randomUUID(), ours, "FraudChecked", "{\"paymentId\":\"" + ours + "\",\"decision\":\"REVIEW\"}");
            event(foreignEvent, foreign, "PaymentCompleted", "{\"paymentId\":\"" + foreign + "\"}");
            await(() -> inboxed(foreignEvent));
            assertThat(status(payment)).isEqualTo("SUBMITTED");

            complete(payment);
            await(() -> "COMPLETED".equals(status(payment)));

            // This test's own bad record is the first and only one of these keys on the DLT
            event(UUID.randomUUID(), ours, "PaymentCompleted", "{not json");
            List<ConsumerRecord<String, String>> dead = awaitDead(dlt, List.of(ours, foreign), 1);
            assertThat(dead.get(0).value()).isEqualTo("{not json");
        }
    }

    @Test
    void invalidEventsGoToThisServicesOwnDlt() {
        UUID key = UUID.randomUUID();
        try (KafkaConsumer<String, String> dlt = dlt()) {
            event(UUID.randomUUID(), key, "PaymentCompleted", "{not json");
            producer.send(new ProducerRecord<>(PaymentEventsListener.TOPIC, key.toString(), "{}"));   // no headers
            event(UUID.randomUUID(), key, "PaymentRefunded", "{\"paymentId\":\"" + key + "\"}");   // unknown type
            event(UUID.randomUUID(), key, "PaymentCompleted", "{}");   // no payment id
            producer.flush();

            assertThat(awaitDead(dlt, List.of(key), 4)).allSatisfy(r -> assertThat(new String(
                    r.headers().lastHeader("kafka_dlt-original-topic").value(), StandardCharsets.UTF_8))
                    .isEqualTo(PaymentEventsListener.TOPIC));
        }
    }

    /** Paid on the last day of the grace period, settled a day later (a fraud review): credited as of the day paid. */
    @Test
    void aPaymentMadeInTimeIsNotLateBecauseItSettledLate() {
        String loan = createLoan();
        clock.advance(Duration.ofDays(41));   // 2027-02-10, last day of grace for instalment 1
        UUID payment = accepted(pay(loan, "2052.27"));
        submitter.runOnce();

        clock.advance(Duration.ofDays(1));
        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));

        assertAmount(payment(loan, payment).get("allocation").get("fees"), "0.00");
        assertAmount(payment(loan, payment).get("allocation").get("interest"), "121.32");   // 41 days
        assertAmount(loan(loan).get("balance").get("fees"), "0.00");
        // One day on the reduced principal: 12000.00 - 1930.95 = 10069.05
        assertAmount(loan(loan).get("balance").get("interest"), "2.48");
    }

    /** The same payment, but it fails: it never counted, so the late fee is due after all. */
    @Test
    void aPaymentThatFailsAfterTheGracePeriodDoesNotStopTheLateFee() {
        String loan = createLoan();
        clock.advance(Duration.ofDays(41));
        UUID payment = accepted(pay(loan, "2052.27"));
        submitter.runOnce();

        clock.advance(Duration.ofDays(1));
        fail(payment, "REVIEW_TIMEOUT");
        await(() -> "FAILED".equals(status(payment)));

        assertAmount(loan(loan).get("balance").get("fees"), "102.61");
    }

    private KafkaConsumer<String, String> dlt() {
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        consumer.subscribe(List.of(PaymentEventsListener.DLT));
        return consumer;
    }

    private static List<ConsumerRecord<String, String>> awaitDead(KafkaConsumer<String, String> dlt, List<UUID> keys,
                                                                  int n) {
        List<String> wanted = keys.stream().map(UUID::toString).toList();
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        Instant deadline = Instant.now().plus(WITHIN);
        while (found.size() < n && Instant.now().isBefore(deadline)) {
            for (ConsumerRecord<String, String> r : dlt.poll(Duration.ofMillis(200))) {
                if (wanted.contains(r.key())) {
                    found.add(r);
                }
            }
        }
        assertThat(found).hasSize(n);
        return found;
    }
}
