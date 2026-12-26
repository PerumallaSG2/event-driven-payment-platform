package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

class PayoffQuoteIntegrationTest extends LoanTestSupport {

    /** Paid before the good-through date: the quoted amount is taken as it is, interest up to that date included. */
    @Test
    void payingTheExactQuoteClosesTheLoan() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2027-01-15");
        assertAmount(quote.get("amount"), "12044.38");   // 15 days
        assertAmount(quote.get("interest"), "44.38");
        assertAmount(quote.get("perDiem"), "2.9589");
        assertThat(quote.get("expiresAt").asString()).isEqualTo("2027-01-16T05:00:00Z");   // midnight in New York

        clock.advance(Duration.ofDays(5));
        assertProblem(pay(loan, "12044.38"), 422, "Overpayment");   // without the quote it is too much today
        UUID payment = accepted(payQuote(loan, quote, "12044.38"));
        submitter.runOnce();
        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));

        JsonNode allocation = payment(loan, payment).get("allocation");
        assertAmount(allocation.get("interest"), "44.38");
        assertAmount(allocation.get("principal"), "12000.00");
        JsonNode closed = loan(loan);
        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.get("closedOn").asString()).isEqualTo("2027-01-05");
        assertAmount(closed.get("balance").get("payoff"), "0.00");
        assertThat(closed.get("nextDue").isNull()).isTrue();
        assertProblem(postQuote(loan, "2027-01-15"), 409, "Loan closed");
    }

    /** Accepted a minute before the quote expires, settled the next day. */
    @Test
    void aQuotePaidInTimeClosesTheLoanHoweverLateItSettles() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2026-12-31");
        clock.advance(Duration.ofMinutes(11 * 60 + 59));   // 23:59 in New York
        UUID payment = accepted(payQuote(loan, quote, "12000.00"));
        submitter.runOnce();

        clock.advance(Duration.ofDays(1));
        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));

        assertThat(loan(loan).get("status").asString()).isEqualTo("CLOSED");
        assertThat(loan(loan).get("closedOn").asString()).isEqualTo("2026-12-31");
    }

    @Test
    void aQuoteStillStandsAfterItsPaymentFailed() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2027-01-15");
        UUID payment = accepted(payQuote(loan, quote, "12044.38"));
        submitter.runOnce();
        fail(payment, "INSUFFICIENT_FUNDS");
        await(() -> "FAILED".equals(status(payment)));

        assertThat(payQuote(loan, quote, "12044.38").status()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void anExpiredQuoteIs409() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2026-12-31");
        clock.advance(Duration.ofHours(12));   // exactly midnight

        assertProblem(payQuote(loan, quote, "12000.00"), 409, "Payoff quote not usable");
    }

    @Test
    void aPaymentInBetweenMakesTheQuoteUnusable() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2027-01-15");
        payAndComplete(loan, "100.00");

        assertProblem(payQuote(loan, quote, "12044.38"), 409, "Payoff quote not usable");
    }

    @Test
    void anotherAmountOrAnotherLoansQuoteIsRefused() {
        String loan = createLoan();
        JsonNode quote = quote(loan, "2027-01-15");

        assertProblem(payQuote(loan, quote, "12044.37"), 422, "Not the quoted amount");
        assertProblem(payQuote(createLoan(), quote, "12044.38"), 404, "Not found");
    }

    @Test
    void noQuoteWhileAPaymentIsInFlight() {
        String loan = createLoan();
        accepted(pay(loan, "100.00"));

        assertProblem(postQuote(loan, "2027-01-15"), 409, "Payment in progress");
    }

    @Test
    void theGoodThroughDateIsTodayTo30DaysAhead() {
        String loan = createLoan();

        assertProblem(postQuote(loan, "2026-12-30"), 400, "Invalid request");
        assertProblem(postQuote(loan, "2027-01-31"), 400, "Invalid request");
        assertThat(postQuote(loan, "2027-01-30").status()).isEqualTo(HttpStatus.CREATED);
        assertProblem(postJson("/loans/" + loan + "/payoff-quotes", null, "{}"), 400, null);
    }

    private JsonNode quote(String loan, String goodThrough) {
        Reply reply = postQuote(loan, goodThrough);
        assertThat(reply.status()).as(reply.body()).isEqualTo(HttpStatus.CREATED);
        return json(reply);
    }

    private Reply postQuote(String loan, String goodThrough) {
        return post("/loans/" + loan + "/payoff-quotes", null, Map.of("goodThrough", goodThrough));
    }

    private Reply payQuote(String loan, JsonNode quote, String amount) {
        return pay(loan, UUID.randomUUID().toString(),
                Map.of("amount", amount, "payoffQuoteId", quote.get("quoteId").asString()));
    }
}
