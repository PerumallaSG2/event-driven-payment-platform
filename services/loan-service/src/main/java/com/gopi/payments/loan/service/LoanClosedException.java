package com.gopi.payments.loan.service;

import java.util.UUID;

/** A payment or quote on a loan that owes nothing (409). */
public class LoanClosedException extends RuntimeException {
    public LoanClosedException(UUID id) {
        super("Loan " + id + " is closed");
    }
}
