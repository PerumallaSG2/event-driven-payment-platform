package com.gopi.payments.loan.domain;

import java.math.BigDecimal;

/** A payment of more than the loan's payoff (422). Nothing is taken, so there is nothing to refund. */
public class OverpaymentException extends RuntimeException {
    public OverpaymentException(BigDecimal amount, BigDecimal payoff) {
        super("Payment of " + amount.toPlainString() + " is more than the payoff of " + payoff.toPlainString());
    }
}
