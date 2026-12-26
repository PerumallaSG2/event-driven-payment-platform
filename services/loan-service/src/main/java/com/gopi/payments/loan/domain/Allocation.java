package com.gopi.payments.loan.domain;

import java.math.BigDecimal;

/** Where one payment went. The parts always add up to the payment. */
public record Allocation(BigDecimal fees, BigDecimal interest, BigDecimal principal) {

    /** The waterfall: fees first, then accrued interest, and only what is left reduces principal. */
    static Allocation of(BigDecimal amount, Owed owed) {
        BigDecimal fees = amount.min(owed.fees());
        BigDecimal interest = amount.subtract(fees).min(owed.interest());
        return new Allocation(fees, interest, amount.subtract(fees).subtract(interest));
    }

    public BigDecimal total() {
        return fees.add(interest).add(principal);
    }
}
