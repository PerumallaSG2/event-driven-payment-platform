package com.gopi.payments.loan.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class InboxRepository {

    private final JdbcClient jdbc;

    public InboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Until the transaction ends, only the caller works on this payment-api payment. Without it, an outcome event and
     * the HTTP response that says whose payment it is could commit at the same moment, each not seeing the other, and
     * the outcome would be lost.
     */
    public void lockPayment(UUID paymentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(CAST(:id AS text), 2))")
                .param("id", paymentId)
                .query((rs, n) -> true)
                .single();
    }

    /**
     * Records the outcome as handled, inside the handler's transaction. False if it already was: a redelivery, which
     * the caller skips. The row only commits together with the handler's own writes.
     */
    public boolean markHandled(UUID eventId, String topic, Outcome outcome) {
        return jdbc.sql("""
                        INSERT INTO inbox (event_id, topic, payment_id, completed, reason)
                        VALUES (:eventId, :topic, :paymentId, :completed, :reason) ON CONFLICT DO NOTHING
                        """)
                .param("eventId", eventId).param("topic", topic).param("paymentId", outcome.paymentId())
                .param("completed", outcome.completed()).param("reason", outcome.reason())
                .update() == 1;
    }

    /** The outcome that already arrived for a payment, if any (the first one, as a final status never changes). */
    public Optional<Outcome> outcomeOf(UUID paymentId) {
        return jdbc.sql("SELECT completed, reason FROM inbox WHERE payment_id = :id ORDER BY received_at LIMIT 1")
                .param("id", paymentId)
                .query((rs, n) -> new Outcome(paymentId, rs.getBoolean("completed"), rs.getString("reason")))
                .optional();
    }
}
