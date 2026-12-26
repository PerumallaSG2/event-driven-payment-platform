package com.gopi.payments.loan.service;

/** The key was already used with a different request (422). */
public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException() {
        super("This Idempotency-Key was already used with a different request");
    }
}
