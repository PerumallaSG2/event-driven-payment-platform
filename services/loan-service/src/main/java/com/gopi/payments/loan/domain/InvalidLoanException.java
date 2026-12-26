package com.gopi.payments.loan.domain;

/** Loan terms that make no sense, such as a first due date before the start (400). */
public class InvalidLoanException extends RuntimeException {
    public InvalidLoanException(String message) {
        super(message);
    }
}
