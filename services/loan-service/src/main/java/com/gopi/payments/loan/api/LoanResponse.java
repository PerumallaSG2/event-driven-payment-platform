package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.Interest;
import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanAccount;
import com.gopi.payments.loan.domain.LoanTerms;
import com.gopi.payments.loan.domain.NextDue;
import com.gopi.payments.loan.domain.Owed;
import com.gopi.payments.loan.domain.PastDue;
import com.gopi.payments.loan.service.LoanService.LoanView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * GET /loans/{id}. {@code balance} is worked out for today; a payment in flight isn't in it yet. {@code nextDue} is
 * the first instalment not fully paid (null once every one is covered), {@code pastDue} the total of all overdue ones
 * (null if there are none).
 */
public record LoanResponse(
        UUID loanId,
        String status,
        UUID borrowerAccountId,
        UUID servicingAccountId,
        String currency,
        BigDecimal principal,
        BigDecimal annualRatePercent,
        int termMonths,
        BigDecimal instalment,
        LocalDate startDate,
        LocalDate firstDueDate,
        BigDecimal lateFeePercent,
        int graceDays,
        Balance balance,
        NextDue nextDue,
        PastDue pastDue,
        BigDecimal totalPaid,
        UUID paymentInFlight,
        Instant createdAt,
        LocalDate closedOn) {

    /** {@code payoff} is the sum: paying it today closes the loan. */
    public record Balance(LocalDate asOf, BigDecimal principal, BigDecimal interest, BigDecimal fees,
                          BigDecimal payoff, BigDecimal perDiem) {}

    public static LoanResponse from(LoanView view) {
        Loan loan = view.loan();
        LoanAccount account = loan.account();
        LoanTerms t = account.terms();
        Owed owed = account.owedOn(view.today());
        return new LoanResponse(loan.id(), loan.status().name(), loan.borrowerAccountId(), loan.servicingAccountId(),
                loan.currency(), t.principal(), t.annualRatePercent(), t.termMonths(),
                account.schedule().get(0).amount(), t.startDate(), t.firstDueDate(), t.lateFeePercent(), t.graceDays(),
                new Balance(view.today(), owed.principal(), owed.interest(), owed.fees(), owed.payoff(),
                        Interest.perDiem(owed.principal(), t.annualRatePercent())),
                account.nextDue().orElse(null), account.pastDueOn(view.today()).orElse(null), account.received(),
                view.paymentInFlight().orElse(null), loan.createdAt(), loan.closedOn());
    }
}
