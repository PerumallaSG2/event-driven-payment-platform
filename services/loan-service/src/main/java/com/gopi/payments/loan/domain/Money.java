package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Amounts are {@link BigDecimal} with two decimals, like every amount on the platform (NUMERIC(19,2)). Rounding is
 * HALF_EVEN: interest is rounded once per payment, and ties going up and down equally often favour neither side.
 */
public final class Money {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

    private Money() {}

    static BigDecimal round(BigDecimal value) {
        return value.setScale(SCALE, ROUNDING);
    }
}
