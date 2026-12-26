package com.gopi.payments.loan.domain;

import java.util.List;

/** The result of a payment: where it went, the account afterwards, and the late fees to store with it. */
public record Applied(Allocation allocation, LoanAccount after, List<LateFee> newLateFees) {
}
