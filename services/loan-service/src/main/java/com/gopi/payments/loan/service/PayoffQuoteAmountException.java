package com.gopi.payments.loan.service;

/** A payment for a quote with another amount than the quote's (422). */
public class PayoffQuoteAmountException extends RuntimeException {
    public PayoffQuoteAmountException(String message) {
        super(message);
    }
}
