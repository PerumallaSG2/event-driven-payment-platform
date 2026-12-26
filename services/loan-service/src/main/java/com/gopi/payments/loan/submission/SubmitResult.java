package com.gopi.payments.loan.submission;

import java.util.UUID;

/** What came of one {@code POST /payments}. The difference that matters: can a payment exist now, or not? */
public sealed interface SubmitResult {

    /** The payment exists under this id, created by this request or by an earlier one with the same key. */
    record Accepted(UUID paymentId) implements SubmitResult {}

    /** A 4xx that repeating won't change. This request created nothing. */
    record Rejected(int status, String detail) implements SubmitResult {}

    /** No connection: this request never arrived. */
    record NotReached(String detail) implements SubmitResult {}

    /** Timeout, 5xx, 409 (an earlier request is still being processed), or an unreadable answer: it may exist. */
    record InDoubt(String detail) implements SubmitResult {}
}
