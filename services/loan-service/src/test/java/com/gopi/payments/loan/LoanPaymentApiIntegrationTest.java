package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** Accepting a payment: the Idempotency-Key, one payment at a time per loan, and never more than the payoff. */
class LoanPaymentApiIntegrationTest extends LoanTestSupport {

    private static final int THREADS = 12;

    @Autowired TransactionTemplate tx;

    private final String key = "key-" + UUID.randomUUID();

    /** Also after the payment completed, when the same request as a new one would be a second payment. */
    @Test
    void aRetriedRequestReplaysTheFirstResponse() {
        String loan = createLoan();
        Map<String, Object> body = Map.of("amount", "2052.27");

        Reply first = pay(loan, key, body);
        Reply second = pay(loan, key, body);
        UUID payment = accepted(first);
        submitter.runOnce();
        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));
        Reply third = pay(loan, key, Map.of("amount", 2052.270));

        assertThat(first.headers().getFirst("Idempotent-Replayed")).isNull();
        assertThat(json(first).get("status").asString()).isEqualTo("PENDING");
        assertThat(json(first).get("effectiveDate").asString()).isEqualTo("2026-12-31");
        for (Reply replay : List.of(second, third)) {
            assertThat(replay.status()).isEqualTo(HttpStatus.CREATED);
            assertThat(replay.body()).isEqualTo(first.body());
            assertThat(replay.headers().getLocation()).isEqualTo(first.headers().getLocation());
            assertThat(replay.headers().getFirst("Idempotent-Replayed")).isEqualTo("true");
        }
        assertThat(paymentsOf(loan)).isEqualTo(1);
    }

    @Test
    void aKeyReusedForAnotherRequestIs422() {
        String loan = createLoan();
        accepted(pay(loan, key, Map.of("amount", "100.00")));

        assertProblem(pay(loan, key, Map.of("amount", "100.01")), 422, "Idempotency-Key reused");
        assertProblem(pay(loan, key, Map.of("amount", "100.00", "payoffQuoteId", UUID.randomUUID())), 422,
                "Idempotency-Key reused");
        assertProblem(pay(createLoan(), key, Map.of("amount", "100.00")), 422, "Idempotency-Key reused");
    }

    @Test
    void aKeyStillBeingProcessedIs409() {
        String loan = createLoan();

        tx.executeWithoutResult(status -> {
            jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 1))", key);   // the other request
            Reply inFlight = pay(loan, key, Map.of("amount", "100.00"));
            assertProblem(inFlight, 409, "Request in progress");
            assertThat(inFlight.headers().getFirst("Retry-After")).isEqualTo("1");
        });

        accepted(pay(loan, key, Map.of("amount", "100.00")));
    }

    @Test
    void aMissingBlankOrTooLongKeyIs400() {
        String loan = createLoan();

        assertProblem(pay(loan, null, Map.of("amount", "100.00")), 400, null);
        assertProblem(pay(loan, " ", Map.of("amount", "100.00")), 400, null);
        assertProblem(pay(loan, "k".repeat(256), Map.of("amount", "100.00")), 400, "Invalid request");
        assertThat(paymentsOf(loan)).isZero();
    }

    @Test
    void invalidAmountsAre400() {
        String loan = createLoan();

        for (String amount : List.of("0", "-1.00", "1.005")) {
            assertProblem(pay(loan, amount), 400, null);
        }
    }

    @Test
    void identicalRequestsAtTheSameMomentCreateOnePayment() throws Exception {
        String loan = createLoan();

        List<Reply> replies = atOnce(() -> pay(loan, key, Map.of("amount", "100.00")));

        assertThat(replies).allSatisfy(r -> assertThat(r.status().value()).isIn(201, 409));
        assertThat(replies.stream().filter(r -> r.status().value() == 201).map(Reply::body).distinct().toList())
                .hasSize(1);
        assertThat(paymentsOf(loan)).isEqualTo(1);
    }

    @Test
    void ofManyPaymentsAtOnceOnlyOneIsAccepted() throws Exception {
        String loan = createLoan();

        List<Reply> replies = atOnce(() -> pay(loan, "100.00"));

        assertThat(replies.stream().filter(r -> r.status().value() == 201).toList()).hasSize(1);
        assertThat(replies.stream().filter(r -> r.status().value() == 409).toList()).hasSize(THREADS - 1);
        assertThat(paymentsOf(loan)).isEqualTo(1);
    }

    /** The rule holds even if the code forgets to check it. */
    @Test
    void theDatabaseRefusesASecondPaymentInFlight() {
        String loan = createLoan();
        accepted(pay(loan, "100.00"));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO loan_payments (id, loan_id, idempotency_key, amount, effective_date, status, request_body,
                    next_attempt_at, created_at)
                VALUES (?, ?, ?, 1.00, DATE '2026-12-31', 'PENDING', '{}', now(), now())
                """, UUID.randomUUID(), UUID.fromString(loan), key))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("loan_payments_one_in_flight");
    }

    @Test
    void moreThanThePayoffIs422AndExactlyThePayoffClosesTheLoan() {
        String loan = createLoan();

        Reply tooMuch = pay(loan, "12000.01");
        assertProblem(tooMuch, 422, "Overpayment");
        assertThat(json(tooMuch).get("detail").asString()).contains("payoff of 12000.00");
        assertThat(paymentsOf(loan)).isZero();

        payAndComplete(loan, "12000.00");
        assertThat(loan(loan).get("status").asString()).isEqualTo("CLOSED");
        assertThat(loan(loan).get("closedOn").asString()).isEqualTo("2026-12-31");
        assertProblem(pay(loan, "0.01"), 409, "Loan closed");
    }

    private int paymentsOf(String loanId) {
        return jdbc.queryForObject("SELECT count(*) FROM loan_payments WHERE loan_id = ?", Integer.class,
                UUID.fromString(loanId));
    }

    private interface Call {
        Reply run();
    }

    private static List<Reply> atOnce(Call call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Reply>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.run();
                }));
            }
            start.countDown();
            List<Reply> replies = new ArrayList<>();
            for (Future<Reply> f : futures) {
                replies.add(f.get());
            }
            return replies;
        }
    }
}
