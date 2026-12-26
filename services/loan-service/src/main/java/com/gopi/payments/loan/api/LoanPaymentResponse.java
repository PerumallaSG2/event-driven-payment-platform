package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.Allocation;
import com.gopi.payments.loan.domain.LoanPayment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One entry of GET /loans/{id}/payments. {@code allocation} is null until COMPLETED; {@code platformPaymentId} is the
 * id in payment-api, null until it has the payment.
 */
public record LoanPaymentResponse(UUID paymentId, String status, String failureReason, BigDecimal amount,
                                  LocalDate effectiveDate, UUID payoffQuoteId, UUID platformPaymentId,
                                  Allocated allocation, Instant createdAt, Instant finishedAt) {

    public record Allocated(BigDecimal fees, BigDecimal interest, BigDecimal principal) {}

    public static LoanPaymentResponse from(LoanPayment p) {
        Allocation a = p.allocation();
        return new LoanPaymentResponse(p.id(), p.status().name(), p.failureReason(), p.amount(), p.effectiveDate(),
                p.payoffQuoteId(), p.platformPaymentId(),
                a == null ? null : new Allocated(a.fees(), a.interest(), a.principal()), p.createdAt(), p.finishedAt());
    }
}
