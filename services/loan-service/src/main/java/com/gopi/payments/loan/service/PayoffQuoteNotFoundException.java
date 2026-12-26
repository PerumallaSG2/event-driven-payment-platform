package com.gopi.payments.loan.service;

import java.util.UUID;

/** The loan has no such quote (404). */
public class PayoffQuoteNotFoundException extends RuntimeException {
    public PayoffQuoteNotFoundException(UUID id) {
        super("No payoff quote with id " + id + " for this loan");
    }
}
