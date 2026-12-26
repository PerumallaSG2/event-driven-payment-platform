package com.gopi.payments.loan.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.ZoneId;

/**
 * @param timeZone       decides which day it is, for every date of every loan
 * @param lateFeePercent late fee of new loans, as a percentage of the overdue part of an instalment
 * @param graceDays      days after a due date before its late fee, for new loans
 * @param maxQuoteDays   how far ahead a payoff quote's good-through date may be
 */
@ConfigurationProperties("loans")
public record LoansProperties(ZoneId timeZone, BigDecimal lateFeePercent, int graceDays, int maxQuoteDays) {
}
