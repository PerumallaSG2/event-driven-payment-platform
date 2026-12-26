package com.gopi.payments.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.gopi.payments.loan.domain.ScheduleTest.terms;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Interest, late fees, the waterfall and payoffs: no Spring, no database. The numbers are in docs/loan-service.md. */
class LoanAccountTest {

    /** 12,000.00 at 9 % over 6 months, first due 2027-01-31: 2,052.27 a month, 5 % late fee after 10 days. */
    private final LoanAccount loan = LoanAccount.open(terms("12000.00", "9", 6, "2026-12-31", "2027-01-31"));

    @Test
    void payingEveryInstalmentOnItsDueDateEndsAtExactlyZero() {
        LoanAccount account = loan;
        for (Instalment i : loan.schedule()) {
            Applied applied = account.pay(i.amount(), i.dueDate());
            assertThat(applied.allocation())
                    .isEqualTo(new Allocation(Money.ZERO, i.interest(), i.principal()));
            account = applied.after();
        }
        assertThat(account.closed()).isTrue();
        assertThat(account.received()).isEqualByComparingTo("12313.58");
    }

    /** Also when some instalments can't cover their interest: the account carries it exactly as the schedule says. */
    @Test
    void aMortgagePaidOnEveryDueDateFollowsItsScheduleToZero() {
        LoanAccount account = LoanAccount.open(terms("250000.00", "6.5", 360, "2027-01-01", "2027-02-08"));
        for (Instalment i : account.schedule()) {
            Applied applied = account.pay(i.amount(), i.dueDate());
            assertThat(applied.allocation())
                    .isEqualTo(new Allocation(Money.ZERO, i.interest(), i.principal()));
            account = applied.after();
            assertThat(account.interest()).isEqualByComparingTo(i.unpaidInterest());
            assertThat(account.principal()).isEqualByComparingTo(i.balanceAfter());
        }
        assertThat(account.closed()).isTrue();
    }

    @Test
    void aLatePaymentPaysTheFeeThenInterestThenPrincipal() {
        LoanAccount afterFirst = loan.pay(amount("2052.27"), date("2027-01-31")).after();

        Applied late = afterFirst.pay(amount("2000.00"), date("2027-03-15"));

        assertThat(late.newLateFees()).containsExactly(new LateFee(2, amount("102.61"), date("2027-03-11")));
        assertThat(late.allocation()).isEqualTo(new Allocation(amount("102.61"), amount("106.45"), amount("1790.94")));
        assertThat(late.allocation().total()).isEqualByComparingTo("2000.00");
        assertThat(late.after().principal()).isEqualByComparingTo("8248.52");
    }

    @Test
    void aPaymentTooSmallForTheInterestLeavesTheRestAndThatRestEarnsNoInterest() {
        Applied small = loan.pay(amount("50.00"), date("2027-01-31"));

        assertThat(small.allocation()).isEqualTo(new Allocation(Money.ZERO, amount("50.00"), amount("0.00")));
        assertThat(small.after().interest()).isEqualByComparingTo("41.73");
        // 28 more days on 12,000.00 of principal: 82.85, on top of the 41.73
        assertThat(small.after().owedOn(date("2027-02-28")).interest()).isEqualByComparingTo("124.58");
    }

    @Test
    void anEarlyExtraPaymentReducesPrincipalAndLaterInterest() {
        LoanAccount after = loan.pay(amount("6000.00"), date("2026-12-31")).after();

        assertThat(after.principal()).isEqualByComparingTo("6000.00");
        assertThat(after.owedOn(date("2027-01-31")).interest()).isEqualByComparingTo("45.86");
        assertThat(after.nextDue()).contains(new NextDue(3, date("2027-03-31"), amount("156.81")));
    }

    @Test
    void theLateFeeComesOnTheDayAfterTheGracePeriod() {
        assertThat(loan.owedOn(date("2027-02-10")).fees()).isEqualByComparingTo("0.00");
        assertThat(loan.owedOn(date("2027-02-11")).fees()).isEqualByComparingTo("102.61");
        assertThat(loan.owedOn(date("2027-02-27")).fees()).isEqualByComparingTo("102.61");
    }

    @Test
    void eachMissedInstalmentGetsOneFeeHoweverOftenThereArePayments() {
        Applied first = loan.pay(amount("1.00"), date("2027-02-11"));
        Applied second = first.after().pay(amount("1.00"), date("2027-02-12"));
        Applied third = second.after().pay(amount("1.00"), date("2027-03-11"));

        assertThat(first.newLateFees()).extracting(LateFee::instalment).containsExactly(1);
        assertThat(second.newLateFees()).isEmpty();
        assertThat(third.newLateFees()).extracting(LateFee::instalment).containsExactly(2);
    }

    @Test
    void theFeeIsOnTheMissingPartOnly() {
        LoanAccount partlyPaid = loan.pay(amount("2000.00"), date("2027-01-31")).after();

        // 5 % of 52.27
        assertThat(partlyPaid.owedOn(date("2027-02-11")).fees()).isEqualByComparingTo("2.61");
    }

    @Test
    void pastDueIsEverythingMissingSinceTheOldestMissedInstalment() {
        assertThat(loan.pastDueOn(date("2027-01-31"))).isEmpty();   // due today
        assertThat(loan.pastDueOn(date("2027-02-01")))
                .contains(new PastDue(amount("2052.27"), date("2027-01-31")));
        assertThat(loan.pastDueOn(date("2027-03-01")))
                .contains(new PastDue(amount("4104.54"), date("2027-01-31")));

        LoanAccount afterOne = loan.pay(amount("2052.27"), date("2027-03-01")).after();
        assertThat(afterOne.pastDueOn(date("2027-03-01")))
                .contains(new PastDue(amount("2052.27"), date("2027-02-28")));
        LoanAccount caughtUp = afterOne.pay(amount("2052.27"), date("2027-03-01")).after();
        assertThat(caughtUp.pastDueOn(date("2027-03-01"))).isEmpty();
    }

    /** After a big early payment the instalments left add up to more than what is owed. */
    @Test
    void pastDueIsNeverMoreThanThePayoff() {
        LoanAccount account = loan.pay(amount("10000.00"), date("2026-12-31")).after();
        LocalDate later = date("2027-12-31");

        assertThat(account.owedOn(later).payoff()).isEqualByComparingTo("2295.68");
        assertThat(account.pastDueOn(later)).contains(new PastDue(amount("2295.68"), date("2027-05-31")));
        LoanAccount closed = account.pay(amount("2295.68"), later).after();
        assertThat(closed.pastDueOn(later)).isEmpty();
    }

    /** The late payment's fee is taken out of it, but it still counts in full towards what was due. */
    @Test
    void anUnpaidLateFeeNeverCausesAnotherOne() {
        Applied late = loan.pay(amount("2052.27"), date("2027-02-20"));
        assertThat(late.allocation().fees()).isEqualByComparingTo("102.61");

        LoanAccount onTime = late.after().pay(amount("2052.27"), date("2027-02-28")).after();

        assertThat(onTime.owedOn(date("2027-03-20")).newLateFees()).isEmpty();
    }

    @Test
    void theExactPayoffClosesTheLoanAndACentMoreIsRefused() {
        BigDecimal payoff = loan.owedOn(date("2027-01-15")).payoff();
        assertThat(payoff).isEqualByComparingTo("12044.38");   // 15 days

        assertThatThrownBy(() -> loan.pay(amount("12044.39"), date("2027-01-15")))
                .isInstanceOf(OverpaymentException.class)
                .hasMessageContaining("12044.38");
        assertThat(loan.pay(amount("12044.37"), date("2027-01-15")).after().closed()).isFalse();
        LoanAccount closed = loan.pay(payoff, date("2027-01-15")).after();
        assertThat(closed.closed()).isTrue();
        assertThat(closed.owedOn(date("2027-12-31")).payoff()).isEqualByComparingTo("0.00");
        assertThat(closed.nextDue()).isEmpty();
    }

    /** Interest up to the good-through date, but no late fee that isn't due on the day of the quote. */
    @Test
    void aQuoteLeavesOutFeesThatAreNotDueYet() {
        Owed quoted = loan.owedOn(date("2027-02-15"), date("2027-02-05"));

        assertThat(quoted.fees()).isEqualByComparingTo("0.00");
        assertThat(quoted.interest()).isEqualByComparingTo("136.11");   // 46 days
        assertThat(loan.owedOn(date("2027-02-15")).fees()).isEqualByComparingTo("102.61");
        assertThat(loan.pay(quoted.payoff(), date("2027-02-15"), date("2027-02-05")).after().closed()).isTrue();
    }

    @Test
    void aLeapYearCostsOneMoreDay() {
        assertThat(Interest.between(amount("10000.00"), new BigDecimal("3.65"), date("2027-01-01"), date("2028-01-01")))
                .isEqualByComparingTo("365.00");
        assertThat(Interest.between(amount("10000.00"), new BigDecimal("3.65"), date("2028-01-01"), date("2029-01-01")))
                .isEqualByComparingTo("366.00");
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    private static LocalDate date(String value) {
        return LocalDate.parse(value);
    }
}
