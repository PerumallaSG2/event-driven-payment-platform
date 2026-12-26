package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The first instalment not fully paid yet, and what is still missing on it. */
public record NextDue(int instalment, LocalDate dueDate, BigDecimal amount) {
}
