package com.gopi.payments.loan.service;

/**
 * A request that passes bean validation but is still invalid, such as borrower = servicing account or a bad key (400).
 */
public class InvalidLoanRequestException extends RuntimeException {
    public InvalidLoanRequestException(String message) {
        super(message);
    }
}
