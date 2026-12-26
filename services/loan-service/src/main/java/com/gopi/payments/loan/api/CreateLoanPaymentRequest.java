package com.gopi.payments.loan.api;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code payoffQuoteId} is only for paying a payoff quote; {@code amount} must then be exactly the quote's. */
public record CreateLoanPaymentRequest(
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
        UUID payoffQuoteId) {
}
