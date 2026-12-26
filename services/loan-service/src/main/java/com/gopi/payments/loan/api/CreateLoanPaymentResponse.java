package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.LoanPayment;
import com.gopi.payments.loan.domain.LoanPaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The answer to an accepted payment. Only fields that never change, and always PENDING as it was then, so a replay is
 * the first response again. GET /loans/{id}/payments has the current status.
 */
public record CreateLoanPaymentResponse(UUID paymentId, UUID loanId, String status, BigDecimal amount,
                                        LocalDate effectiveDate) {

    public static CreateLoanPaymentResponse from(LoanPayment p) {
        return new CreateLoanPaymentResponse(p.id(), p.loanId(), LoanPaymentStatus.PENDING.name(), p.amount(),
                p.effectiveDate());
    }
}
