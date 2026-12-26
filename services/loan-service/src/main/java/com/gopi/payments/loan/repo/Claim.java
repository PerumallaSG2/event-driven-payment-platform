package com.gopi.payments.loan.repo;

import com.gopi.payments.loan.domain.LoanPaymentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A payment the worker took to submit (PENDING) or to check (SUBMITTED).
 *
 * @param attempts    this claim's number; a worker that lost its claim meanwhile can't overwrite a newer one's result
 * @param claimedAt   when this claim was taken
 * @param firstSentAt the first request that may have reached payment-api: {@code claimedAt} if that is this one
 */
public record Claim(UUID id, UUID loanId, LoanPaymentStatus status, UUID platformPaymentId, String requestBody,
                    int attempts, Instant claimedAt, Instant firstSentAt, Instant createdAt) {

    /** An earlier request may have created the payment, whatever the answer to this one is. */
    public boolean maybeSentBefore() {
        return firstSentAt.isBefore(claimedAt);
    }
}
