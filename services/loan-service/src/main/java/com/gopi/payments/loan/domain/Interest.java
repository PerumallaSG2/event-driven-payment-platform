package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Simple daily interest, actual/365 fixed: {@code principal x rate x days / 365}, with the real number of days between
 * two dates and always 365 in the divisor (a leap year therefore costs one day more). Only principal earns interest;
 * unpaid interest and fees do not.
 */
public final class Interest {

    /** 365 days x 100, because the rate is a percentage. */
    private static final BigDecimal DIVISOR = BigDecimal.valueOf(365 * 100);
    private static final int PER_DIEM_SCALE = 4;

    private Interest() {}

    /** Interest from one date to another, rounded once, to cents. Zero when {@code to} isn't after {@code from}. */
    public static BigDecimal between(BigDecimal principal, BigDecimal annualRatePercent, LocalDate from, LocalDate to) {
        long days = Math.max(0, ChronoUnit.DAYS.between(from, to));
        return principal.multiply(annualRatePercent).multiply(BigDecimal.valueOf(days))
                .divide(DIVISOR, Money.SCALE, Money.ROUNDING);
    }

    /**
     * One day's interest, to four decimals. For display: amounts owed are computed by {@link #between}, not by adding
     * up rounded days.
     */
    public static BigDecimal perDiem(BigDecimal principal, BigDecimal annualRatePercent) {
        return principal.multiply(annualRatePercent).divide(DIVISOR, PER_DIEM_SCALE, Money.ROUNDING);
    }
}
