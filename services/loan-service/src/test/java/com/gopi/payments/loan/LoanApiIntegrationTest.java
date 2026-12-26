package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

class LoanApiIntegrationTest extends LoanTestSupport {

    @Test
    void aNewLoanIsExactlyWhatALaterGetReturns() {
        Map<String, Object> body = loanBody();

        Reply created = post("/loans", null, body);

        assertThat(created.status()).as(created.body()).isEqualTo(HttpStatus.CREATED);
        JsonNode loan = json(created);
        String id = loan.get("loanId").asString();
        assertThat(created.headers().getLocation()).hasToString("/loans/" + id);
        assertThat(json(get("/loans/" + id))).isEqualTo(loan);
        assertThat(loan.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(loan.get("borrowerAccountId").asString()).isEqualTo(body.get("borrowerAccountId"));
        assertThat(loan.get("startDate").asString()).isEqualTo("2026-12-31");
        assertAmount(loan.get("instalment"), "2052.27");
        assertThat(loan.get("pastDue").isNull()).isTrue();
        assertAmount(loan.get("balance").get("payoff"), "12000.00");
        assertAmount(loan.get("balance").get("perDiem"), "2.9589");
        assertThat(loan.get("nextDue").get("dueDate").asString()).isEqualTo("2027-01-31");
    }

    @Test
    void theScheduleHasOneRowPerInstalment() {
        JsonNode rows = json(get("/loans/" + createLoan() + "/schedule")).get("instalments");

        assertThat(rows.size()).isEqualTo(6);
        assertThat(rows.get(1).get("dueDate").asString()).isEqualTo("2027-02-28");
        assertThat(rows.get(1).get("days").intValue()).isEqualTo(28);
        assertAmount(rows.get(1).get("interest"), "69.31");
        assertThat(rows.get(2).get("dueDate").asString()).isEqualTo("2027-03-31");
        assertAmount(rows.get(5).get("amount"), "2052.23");
        assertAmount(rows.get(5).get("balanceAfter"), "0.00");
    }

    @Test
    void pastDueIsTheTotalOfAllMissedInstalments() {
        String id = createLoan();

        clock.advance(Duration.ofDays(60));   // 2027-03-01: two missed, nextDue only shows the first
        JsonNode loan = loan(id);

        assertAmount(loan.get("nextDue").get("amount"), "2052.27");
        assertAmount(loan.get("pastDue").get("amount"), "4104.54");
        assertThat(loan.get("pastDue").get("since").asString()).isEqualTo("2027-01-31");
        payAndComplete(id, "4104.54");
        assertThat(loan(id).get("pastDue").isNull()).isTrue();
    }

    /** Its first period is longer than a month and costs more interest than one instalment. */
    @Test
    void aMortgageWithALongFirstPeriodIsAccepted() {
        Map<String, Object> body = with("principal", "250000.00");
        body.put("annualRatePercent", "6.5");
        body.put("termMonths", 360);
        body.put("firstDueDate", "2027-02-08");

        Reply created = post("/loans", null, body);

        assertThat(created.status()).as(created.body()).isEqualTo(HttpStatus.CREATED);
        JsonNode rows = json(get("/loans/" + json(created).get("loanId").asString() + "/schedule")).get("instalments");
        assertThat(rows.size()).isEqualTo(360);
        assertThat(rows.get(0).get("unpaidInterest").decimalValue()).isPositive();
        assertAmount(rows.get(0).get("balanceAfter"), "250000.00");
        assertAmount(rows.get(359).get("balanceAfter"), "0.00");
    }

    /** Reading works out interest and late fees for today and stores nothing. */
    @Test
    void theBalanceGrowsByTheDayWithoutAnyJob() {
        String id = createLoan();

        clock.advance(Duration.ofDays(31));
        assertAmount(loan(id).get("balance").get("interest"), "91.73");
        clock.advance(Duration.ofDays(11));   // 2027-02-11, one day after the grace period
        JsonNode balance = loan(id).get("balance");

        assertThat(balance.get("asOf").asString()).isEqualTo("2027-02-11");
        assertAmount(balance.get("interest"), "124.27");
        assertAmount(balance.get("fees"), "102.61");
        assertAmount(balance.get("payoff"), "12226.88");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM late_fees WHERE loan_id = ?", Integer.class,
                UUID.fromString(id))).isZero();
    }

    /** 23:30 in New York is already the next day in UTC; the loan's dates follow New York. */
    @Test
    void theDayIsTheOneInTheBusinessTimeZone() {
        clock.advance(Duration.ofMinutes(11 * 60 + 30));

        assertThat(loan(createLoan()).get("startDate").asString()).isEqualTo("2026-12-31");
    }

    @Test
    void errorsAreProblemDetails() {
        assertProblem(post("/loans", null, with("principal", "0")), 400, null);
        assertProblem(post("/loans", null, with("principal", "100.001")), 400, null);
        assertProblem(post("/loans", null, with("annualRatePercent", "-1")), 400, null);
        assertProblem(post("/loans", null, with("termMonths", 0)), 400, null);
        assertProblem(post("/loans", null, with("termMonths", null)), 400, null);
        assertProblem(post("/loans", null, with("currency", "usd")), 400, null);
        assertProblem(post("/loans", null, with("firstDueDate", "2026-12-31")), 400, "Invalid request");
        assertProblem(post("/loans", null, with("firstDueDate", "2027-06-30")), 400, "Invalid request");
        Map<String, Object> sameAccounts = loanBody();
        sameAccounts.put("servicingAccountId", sameAccounts.get("borrowerAccountId"));
        assertProblem(post("/loans", null, sameAccounts), 400, "Invalid request");
        assertProblem(postJson("/loans", null, "{not json"), 400, null);
        assertProblem(get("/loans/not-a-uuid"), 400, null);

        String unknown = "/loans/" + UUID.randomUUID();
        assertProblem(get(unknown), 404, "Not found");
        assertProblem(get(unknown + "/schedule"), 404, "Not found");
        assertProblem(get(unknown + "/payments"), 404, "Not found");
        assertProblem(post(unknown + "/payments", "key-" + UUID.randomUUID(), Map.of("amount", "1.00")), 404,
                "Not found");
        assertProblem(post(unknown + "/payoff-quotes", null, Map.of("goodThrough", "2026-12-31")), 404, "Not found");
    }

    private static Map<String, Object> with(String field, Object value) {
        Map<String, Object> body = loanBody();
        body.put(field, value);
        return body;
    }
}
