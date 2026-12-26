package com.gopi.payments.loan.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * {@code annualRatePercent} 7.5 means 7.5 % a year. Both accounts are ledger accounts: repayments go from the
 * borrower's to the servicing account. termMonths is an {@code Integer} because Jackson 3 fails on a missing primitive.
 */
public record CreateLoanRequest(
        @NotNull UUID borrowerAccountId,
        @NotNull UUID servicingAccountId,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be a three-letter ISO currency code") String currency,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal principal,
        @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal annualRatePercent,
        @NotNull @Min(1) @Max(480) Integer termMonths,
        @NotNull LocalDate firstDueDate) {
}
