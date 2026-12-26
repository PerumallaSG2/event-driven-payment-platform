package com.gopi.payments.loan.service;

import java.util.UUID;

/** No such loan (404). */
public class LoanNotFoundException extends RuntimeException {
    public LoanNotFoundException(UUID id) {
        super("No loan with id " + id);
    }
}
