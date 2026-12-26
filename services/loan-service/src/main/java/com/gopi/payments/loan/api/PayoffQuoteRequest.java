package com.gopi.payments.loan.api;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record PayoffQuoteRequest(@NotNull LocalDate goodThrough) {
}
