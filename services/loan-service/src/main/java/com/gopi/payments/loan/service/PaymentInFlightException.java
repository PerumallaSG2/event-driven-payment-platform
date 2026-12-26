package com.gopi.payments.loan.service;

import java.util.UUID;

/**
 * The loan has a payment whose outcome isn't known yet, so its balance can't be paid or quoted until then (409).
 */
public class PaymentInFlightException extends RuntimeException {
    public PaymentInFlightException(UUID loanId, UUID paymentId) {
        super("Loan " + loanId + " has a payment in progress: " + paymentId);
    }
}
