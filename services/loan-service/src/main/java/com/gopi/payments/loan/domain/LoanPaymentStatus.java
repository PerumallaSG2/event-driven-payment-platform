package com.gopi.payments.loan.domain;

public enum LoanPaymentStatus {
    /** Accepted here, not confirmed by payment-api yet. */
    PENDING,
    /** payment-api has it; waiting for the outcome (up to a day if it goes to review). */
    SUBMITTED,
    /** payment-api may or may not have it, and asking again is no longer safe: a person has to look. */
    UNKNOWN,
    /** The money moved and the loan was credited. */
    COMPLETED,
    /** No money moved; the loan is unchanged. */
    FAILED;

    /** Blocks another payment on the same loan. Must match the index loan_payments_one_in_flight. */
    public boolean inFlight() {
        return this == PENDING || this == SUBMITTED || this == UNKNOWN;
    }
}
