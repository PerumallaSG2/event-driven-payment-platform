package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a loan owes on a date.
 *
 * @param fees        unpaid late fees, including {@code newLateFees}
 * @param newLateFees fees that became due since the last payment and aren't stored yet
 */
public record Owed(BigDecimal principal, BigDecimal interest, BigDecimal fees, List<LateFee> newLateFees) {

    /** Paying exactly this closes the loan. */
    public BigDecimal payoff() {
        return principal.add(interest).add(fees);
    }
}
