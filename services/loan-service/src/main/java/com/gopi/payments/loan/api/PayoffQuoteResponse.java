package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.PayoffQuote;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Pay {@code amount} with this {@code quoteId} before {@code expiresAt} and the loan is closed. {@code perDiem} is one
 * day's interest, for information; it is already in the amount up to {@code goodThrough}.
 */
public record PayoffQuoteResponse(UUID quoteId, UUID loanId, BigDecimal amount, BigDecimal principal,
                                  BigDecimal interest, BigDecimal fees, BigDecimal perDiem, LocalDate goodThrough,
                                  Instant expiresAt) {

    public static PayoffQuoteResponse from(PayoffQuote q) {
        return new PayoffQuoteResponse(q.id(), q.loanId(), q.amount(), q.principal(), q.interest(), q.fees(),
                q.perDiem(), q.goodThrough(), q.expiresAt());
    }
}
