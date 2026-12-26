package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of the schedule: what is due, and how it splits if every instalment is paid exactly on its due date.
 *
 * @param days           days of interest since the previous due date (the start date for the first)
 * @param interest       the part of the instalment that pays interest
 * @param unpaidInterest interest the instalment doesn't cover, carried to the next one; it earns no interest itself.
 *                       Zero except after a long period early in a long loan
 * @param balanceAfter   principal left once this instalment is paid
 */
public record Instalment(int number, LocalDate dueDate, int days, BigDecimal amount, BigDecimal interest,
                         BigDecimal principal, BigDecimal unpaidInterest, BigDecimal balanceAfter) {
}
