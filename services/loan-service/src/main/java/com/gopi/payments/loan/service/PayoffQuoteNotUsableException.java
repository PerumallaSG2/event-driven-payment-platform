package com.gopi.payments.loan.service;

/** The quote expired, or the balance changed since it was made (409). */
public class PayoffQuoteNotUsableException extends RuntimeException {
    public PayoffQuoteNotUsableException(String message) {
        super(message);
    }
}
