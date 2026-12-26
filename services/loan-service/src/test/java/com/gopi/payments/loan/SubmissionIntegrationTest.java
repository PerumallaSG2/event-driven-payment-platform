package com.gopi.payments.loan;

import static com.gopi.payments.loan.PaymentApiStub.createdButSlow;
import static com.gopi.payments.loan.PaymentApiStub.error;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Getting an accepted payment into payment-api exactly once, whatever goes wrong on the way. */
class SubmissionIntegrationTest extends LoanTestSupport {

    @Test
    void theRequestHasEverythingPaymentApiAsksFor() {
        Map<String, Object> body = loanBody();
        String loan = json(post("/loans", null, body)).get("loanId").asString();
        UUID payment = accepted(pay(loan, "2052.27"));

        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("SUBMITTED");
        assertThat(payment(loan, payment).get("platformPaymentId").asString())
                .isEqualTo(PAYMENT_API.idFor(payment).toString());
        JsonNode sent = objectMapper.readTree(PAYMENT_API.bodiesFor(payment).get(0));
        assertThat(sent.get("payerAccountId").asString()).isEqualTo(body.get("borrowerAccountId"));
        assertThat(sent.get("merchantAccountId").asString()).isEqualTo(body.get("servicingAccountId"));
        assertAmount(sent.get("amount"), "2052.27");
        assertThat(sent.get("currency").asString()).isEqualTo("USD");
        assertThat(sent.get("cardId").asString()).isEqualTo("loan-" + loan);
        assertThat(sent.get("merchant").asString()).isEqualTo("Loan Servicing");
        assertThat(sent.get("merchantCategory").asString()).isEqualTo("LOAN_PAYMENT");
        assertThat(sent.get("city").asString()).isEqualTo("New York");
        assertThat(sent.get("latitude").doubleValue()).isEqualTo(40.7128);
        assertThat(sent.get("longitude").doubleValue()).isEqualTo(-74.0060);
        assertThat(sent.get("timestamp").asString()).isEqualTo("2026-12-31T12:00:00-05:00");
        assertThat(sent.properties()).hasSize(11);
    }

    /** The payment was created but the answer got lost: the retry must find it, not make a second one. */
    @Test
    void aLostResponseIsRetriedWithTheSameKeyAndBody() {
        UUID payment = accepted(pay(createLoan(), "100.00"));
        PAYMENT_API.next(payment, createdButSlow(Duration.ofSeconds(3)));

        submitter.runOnce();
        assertThat(status(payment)).isEqualTo("PENDING");
        submitter.runOnce();   // not due yet
        assertThat(PAYMENT_API.bodiesFor(payment)).hasSize(1);

        clock.advance(Duration.ofMinutes(1));
        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("SUBMITTED");
        List<String> bodies = PAYMENT_API.bodiesFor(payment);
        assertThat(bodies).hasSize(2);
        assertThat(bodies.get(1)).isEqualTo(bodies.get(0));
    }

    @Test
    void serverErrorsAndABusyKeyAreRetried() {
        UUID payment = accepted(pay(createLoan(), "100.00"));
        PAYMENT_API.next(payment, error(500), error(409), error(503));

        for (int i = 0; i < 4; i++) {
            submitter.runOnce();
            clock.advance(Duration.ofMinutes(1));
        }

        assertThat(status(payment)).isEqualTo("SUBMITTED");
        assertThat(PAYMENT_API.bodiesFor(payment)).hasSize(4);
    }

    /** As a crash leaves it: claimed, no answer stored. Nobody touches it until the lease is over. */
    @Test
    void aPaymentWhoseWorkerDiedIsSubmittedWhenItsLeaseRunsOut() {
        UUID payment = accepted(pay(createLoan(), "100.00"));
        jdbc.update("""
                UPDATE loan_payments SET attempts = 1, first_sent_at = created_at,
                    next_attempt_at = created_at + interval '1 minute' WHERE id = ?
                """, payment);

        submitter.runOnce();
        assertThat(status(payment)).isEqualTo("PENDING");
        clock.advance(Duration.ofMinutes(1));
        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("SUBMITTED");
    }

    @Test
    void aRefusedPaymentFailsAndTheLoanCanBePaidAgain() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        PAYMENT_API.next(payment, error(400));

        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("FAILED");
        assertThat(payment(loan, payment).get("failureReason").asString()).isEqualTo("PAYMENT_API_REJECTED");
        assertThat(PAYMENT_API.bodiesFor(payment)).hasSize(1);
        payAndComplete(loan, "100.00");
    }

    /** The first request may have created the payment, so a refusal of the second one proves nothing. */
    @Test
    void aRefusalAfterALostResponseIsUnknownAndBlocksTheLoan() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        PAYMENT_API.next(payment, createdButSlow(Duration.ofSeconds(3)), error(400));

        submitter.runOnce();
        clock.advance(Duration.ofMinutes(1));
        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("UNKNOWN");
        assertProblem(pay(loan, "100.00"), 409, "Payment in progress");
    }

    /** payment-api forgets the key after 24 h; sending it again then would take the money twice. */
    @Test
    void afterTheWindowAPossiblySentPaymentIsNotSentAgain() {
        UUID payment = accepted(pay(createLoan(), "100.00"));
        PAYMENT_API.next(payment, createdButSlow(Duration.ofSeconds(3)));
        submitter.runOnce();

        clock.advance(Duration.ofHours(20));
        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("UNKNOWN");
        clock.advance(Duration.ofDays(1));
        submitter.runOnce();
        assertThat(PAYMENT_API.bodiesFor(payment)).hasSize(1);
    }

    @Test
    void afterTheWindowAPaymentThatWasNeverSentFails() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));

        clock.advance(Duration.ofHours(20));   // the worker was down all this time
        submitter.runOnce();

        assertThat(status(payment)).isEqualTo("FAILED");
        assertThat(payment(loan, payment).get("failureReason").asString()).isEqualTo("PAYMENT_API_UNREACHABLE");
        assertThat(PAYMENT_API.bodiesFor(payment)).isEmpty();
    }

    /** A fraud review can take a day, longer than the submission window: a submitted payment just waits. */
    @Test
    void aPaymentInReviewStaysSubmittedForAsLongAsItTakes() {
        String loan = createLoan();
        UUID payment = accepted(pay(loan, "100.00"));
        submitter.runOnce();
        PAYMENT_API.status(PAYMENT_API.idFor(payment), "PENDING_REVIEW", null);

        clock.advance(Duration.ofHours(23));
        submitter.runOnce();
        assertThat(status(payment)).isEqualTo("SUBMITTED");
        assertProblem(pay(loan, "100.00"), 409, "Payment in progress");

        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));
        assertThat(PAYMENT_API.bodiesFor(payment)).hasSize(1);
    }

    /** E.g. the event went to the DLT because the database was down: payment-api is asked instead. */
    @Test
    void anOutcomeWhoseEventNeverCameIsFoundByAskingPaymentApi() {
        String loan = createLoan();
        UUID completed = accepted(pay(loan, "100.00"));
        submitter.runOnce();
        PAYMENT_API.status(PAYMENT_API.idFor(completed), "COMPLETED", null);
        clock.advance(Duration.ofMinutes(15));
        submitter.runOnce();
        assertThat(status(completed)).isEqualTo("COMPLETED");
        assertAmount(loan(loan).get("balance").get("principal"), "11900.00");

        UUID failed = accepted(pay(loan, "100.00"));
        submitter.runOnce();
        PAYMENT_API.status(PAYMENT_API.idFor(failed), "FAILED", "FRAUD_BLOCKED");
        clock.advance(Duration.ofMinutes(15));
        submitter.runOnce();
        assertThat(status(failed)).isEqualTo("FAILED");
        assertThat(payment(loan, failed).get("failureReason").asString()).isEqualTo("FRAUD_BLOCKED");
    }
}
