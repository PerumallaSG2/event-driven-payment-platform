package com.gopi.payments.loan.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A loan as stored.
 *
 * @param version  goes up with every applied payment; a payoff quote is only good for the version it was made for
 * @param closedOn the day of the payment that closed it; null while active
 */
public record Loan(UUID id, UUID borrowerAccountId, UUID servicingAccountId, String currency, LoanAccount account,
                   long version, Instant createdAt, LocalDate closedOn) {

    public LoanStatus status() {
        return account.closed() ? LoanStatus.CLOSED : LoanStatus.ACTIVE;
    }
}
