package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A fixed amount that closes the loan if paid by {@code goodThrough}. It includes interest up to that date, also when
 * it is paid earlier, and the late fees due on {@code quotedOn}.
 *
 * @param expiresAt   the end of {@code goodThrough} in the business time zone
 * @param loanVersion the loan's version it was made for; any payment applied since makes it unusable
 */
public record PayoffQuote(UUID id, UUID loanId, BigDecimal amount, BigDecimal principal, BigDecimal interest,
                          BigDecimal fees, BigDecimal perDiem, LocalDate quotedOn, LocalDate goodThrough,
                          Instant expiresAt, long loanVersion, Instant createdAt) {
}
