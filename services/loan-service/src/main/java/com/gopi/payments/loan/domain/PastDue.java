package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Everything missing on instalments whose due date has passed, without late fees.
 *
 * @param since the due date of the oldest of them
 */
public record PastDue(BigDecimal amount, LocalDate since) {
}
