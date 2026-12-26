package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A payment on a loan. Its id is also the Idempotency-Key towards payment-api.
 *
 * @param effectiveDate     the day it was made, in the business time zone; it is credited as of this day, however long
 *                          it takes to settle
 * @param payoffQuoteId     the quote it pays, or null
 * @param platformPaymentId payment-api's id, once known
 * @param allocation        where the money went; null until COMPLETED
 */
public record LoanPayment(UUID id, UUID loanId, BigDecimal amount, LocalDate effectiveDate, UUID payoffQuoteId,
                          LoanPaymentStatus status, UUID platformPaymentId, String failureReason,
                          Allocation allocation, Instant createdAt, Instant finishedAt) {
}
