package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * What was agreed when the loan was made; never changes. The late-fee terms are copied from the configuration at that
 * moment, so a later configuration change doesn't touch existing loans.
 *
 * @param annualRatePercent 7.5 means 7.5 % a year; 0 is allowed
 * @param startDate         interest runs from here
 * @param lateFeePercent    late fee as a percentage of the overdue part of an instalment
 * @param graceDays         days after a due date before its late fee
 */
public record LoanTerms(BigDecimal principal, BigDecimal annualRatePercent, int termMonths, LocalDate startDate,
                        LocalDate firstDueDate, BigDecimal lateFeePercent, int graceDays) {

    public static final int MAX_TERM_MONTHS = 480;
    public static final int RATE_SCALE = 4;
    /** The first period may be longer than a month, but not open-ended: its interest is all due at once. */
    static final int MAX_MONTHS_TO_FIRST_DUE_DATE = 2;

    public LoanTerms {
        principal = exact(principal, Money.SCALE, "principal");
        annualRatePercent = exact(annualRatePercent, RATE_SCALE, "annualRatePercent");
        lateFeePercent = exact(lateFeePercent, 2, "lateFeePercent");
        require(principal.signum() > 0, "principal must be positive");
        require(annualRatePercent.signum() >= 0 && annualRatePercent.compareTo(BigDecimal.valueOf(100)) <= 0,
                "annualRatePercent must be between 0 and 100");
        require(termMonths >= 1 && termMonths <= MAX_TERM_MONTHS, "termMonths must be 1-" + MAX_TERM_MONTHS);
        require(firstDueDate.isAfter(startDate), "firstDueDate must be after the start date " + startDate);
        require(!firstDueDate.isAfter(startDate.plusMonths(MAX_MONTHS_TO_FIRST_DUE_DATE)),
                "firstDueDate must be within " + MAX_MONTHS_TO_FIRST_DUE_DATE + " months of the start date " + startDate);
        require(lateFeePercent.signum() >= 0 && graceDays >= 0, "late-fee terms must not be negative");
    }

    /**
     * Always counted from the first due date, never from the previous one: Jan 31 gives Feb 28, then Mar 31 again
     * (chaining would stay on the 28th for good).
     */
    public LocalDate dueDate(int number) {
        return firstDueDate.plusMonths(number - 1L);
    }

    private static BigDecimal exact(BigDecimal value, int scale, String name) {
        try {
            return value.setScale(scale, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new InvalidLoanException(name + " has more than " + scale + " decimals");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidLoanException(message);
        }
    }
}
