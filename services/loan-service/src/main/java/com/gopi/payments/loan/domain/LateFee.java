package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The late fee of one instalment. Charged at most once per instalment, on the first day after its grace period. */
public record LateFee(int instalment, BigDecimal amount, LocalDate chargedOn) {
}
