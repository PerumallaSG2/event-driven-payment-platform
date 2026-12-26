package com.gopi.payments.loan.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduleTest {

    @Test
    void monthEndDueDatesReturnToTheMonthEnd() {
        List<Instalment> rows = Schedule.of(terms("1200.00", "0", 14, "2026-12-31", "2027-01-31"));

        assertThat(rows.get(0).dueDate()).isEqualTo(LocalDate.parse("2027-01-31"));
        assertThat(rows.get(1).dueDate()).isEqualTo(LocalDate.parse("2027-02-28"));
        assertThat(rows.get(2).dueDate()).isEqualTo(LocalDate.parse("2027-03-31"));
        assertThat(rows.get(3).dueDate()).isEqualTo(LocalDate.parse("2027-04-30"));
        assertThat(rows.get(13).dueDate()).isEqualTo(LocalDate.parse("2028-02-29"));
    }

    /** The worked example of docs/loan-service.md. */
    @Test
    void interestFollowsTheRealDaysOfEachMonth() {
        List<Instalment> rows = Schedule.of(terms("12000.00", "9", 6, "2026-12-31", "2027-01-31"));

        assertThat(rows).containsExactly(
                row(1, "2027-01-31", 31, "2052.27", "91.73", "1960.54", "10039.46"),
                row(2, "2027-02-28", 28, "2052.27", "69.31", "1982.96", "8056.50"),
                row(3, "2027-03-31", 31, "2052.27", "61.58", "1990.69", "6065.81"),
                row(4, "2027-04-30", 30, "2052.27", "44.87", "2007.40", "4058.41"),
                row(5, "2027-05-31", 31, "2052.27", "31.02", "2021.25", "2037.16"),
                row(6, "2027-06-30", 30, "2052.23", "15.07", "2037.16", "0.00"));
    }

    @Test
    void aZeroPercentLoanIsSplitEvenlyAndTheLastInstalmentIsTheRest() {
        List<Instalment> rows = Schedule.of(terms("100.00", "0", 3, "2027-01-01", "2027-01-31"));

        assertThat(rows).extracting(Instalment::amount).containsExactly(
                new BigDecimal("33.34"), new BigDecimal("33.34"), new BigDecimal("33.32"));
        assertThat(rows).extracting(Instalment::interest).containsOnly(new BigDecimal("0.00"));
    }

    @ParameterizedTest
    @CsvSource({"0.03, 0, 3", "999.99, 7.25, 7", "15000.00, 4.9, 60", "250000.00, 6.5, 360", "5000.00, 35.99, 24",
            "100000.00, 18, 360"})
    void principalPartsAddUpExactlyAndOnlyTheLastInstalmentIsSmaller(String principal, String rate, int months) {
        List<Instalment> rows = Schedule.of(terms(principal, rate, months, "2027-01-15", "2027-02-15"));

        assertThat(rows).hasSize(months);
        assertThat(rows.stream().map(Instalment::principal).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(principal);
        assertThat(rows.get(months - 1).balanceAfter()).isEqualByComparingTo("0");
        assertThat(rows.subList(0, months - 1)).extracting(Instalment::amount).containsOnly(rows.get(0).amount());
        assertThat(rows.get(months - 1).amount()).isPositive().isLessThanOrEqualTo(rows.get(0).amount());
        assertThat(rows).allSatisfy(r -> assertThat(r.amount()).isEqualTo(r.interest().add(r.principal())));
    }

    /** 38 days of interest are 1,691.78, more than the instalment: the rest is paid by the second one. */
    @Test
    void aMortgageWithALongFirstPeriodCarriesTheInterestItCannotCover() {
        List<Instalment> rows = Schedule.of(terms("250000.00", "6.5", 360, "2027-01-01", "2027-02-08"));

        assertThat(rows).hasSize(360);
        assertThat(rows.get(0)).isEqualTo(new Instalment(1, LocalDate.parse("2027-02-08"), 38,
                new BigDecimal("1582.70"), new BigDecimal("1582.70"), new BigDecimal("0.00"),
                new BigDecimal("109.08"), new BigDecimal("250000.00")));
        // 28 days are 1,246.58, plus the 109.08; nothing on the 109.08 itself
        assertThat(rows.get(1).interest()).isEqualByComparingTo("1355.66");
        assertThat(rows.get(1).unpaidInterest()).isEqualByComparingTo("0.00");
        assertThat(rows.get(1).principal()).isEqualByComparingTo("227.04");
        assertThat(rows.get(359).balanceAfter()).isEqualByComparingTo("0.00");
    }

    /** One cent is the smallest instalment there is, so ten cents can't take twelve months. */
    @Test
    void aTinyLoanIsPaidOffBeforeItsTermEnds() {
        List<Instalment> rows = Schedule.of(terms("0.10", "0", 12, "2027-01-01", "2027-02-01"));

        assertThat(rows).hasSize(10);
        assertThat(rows).extracting(Instalment::amount).containsOnly(new BigDecimal("0.01"));
    }

    @Test
    void oneCentLessThanTheInstalmentWouldNotPayOffTheLoan() {
        LoanTerms terms = terms("12000.00", "9", 6, "2026-12-31", "2027-01-31");
        LoanAccount account = LoanAccount.open(terms);
        for (int number = 1; number <= 6; number++) {
            account = account.pay(new BigDecimal("2052.26"), terms.dueDate(number)).after();
        }

        assertThat(account.principal()).isEqualByComparingTo("0.02");
    }

    @Test
    void impossibleTermsAreRejected() {
        assertThatThrownBy(() -> terms("0.00", "5", 12, "2027-01-01", "2027-02-01"))
                .isInstanceOf(InvalidLoanException.class);
        assertThatThrownBy(() -> terms("100.001", "5", 12, "2027-01-01", "2027-02-01"))
                .isInstanceOf(InvalidLoanException.class);
        assertThatThrownBy(() -> terms("100.00", "-1", 12, "2027-01-01", "2027-02-01"))
                .isInstanceOf(InvalidLoanException.class);
        assertThatThrownBy(() -> terms("100.00", "5", 481, "2027-01-01", "2027-02-01"))
                .isInstanceOf(InvalidLoanException.class);
        assertThatThrownBy(() -> terms("100.00", "5", 12, "2027-01-01", "2027-01-01"))
                .isInstanceOf(InvalidLoanException.class);
        assertThatThrownBy(() -> terms("100.00", "5", 12, "2027-01-01", "2027-03-02"))
                .isInstanceOf(InvalidLoanException.class);
    }

    static LoanTerms terms(String principal, String rate, int months, String start, String firstDue) {
        return new LoanTerms(new BigDecimal(principal), new BigDecimal(rate), months, LocalDate.parse(start),
                LocalDate.parse(firstDue), new BigDecimal("5.00"), 10);
    }

    private static Instalment row(int number, String due, int days, String amount, String interest, String principal,
                                  String balance) {
        return new Instalment(number, LocalDate.parse(due), days, new BigDecimal(amount), new BigDecimal(interest),
                new BigDecimal(principal), new BigDecimal("0.00"), new BigDecimal(balance));
    }
}
