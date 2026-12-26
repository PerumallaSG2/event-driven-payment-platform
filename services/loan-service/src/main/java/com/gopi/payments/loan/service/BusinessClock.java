package com.gopi.payments.loan.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The only place that asks what time it is. Dates are in {@code loans.time-zone}: a payment made at 23:30 in New York
 * counts for that day, even though it is already tomorrow in UTC, where the server probably runs.
 */
@Component
public class BusinessClock {

    private final Clock clock;
    private final LoansProperties properties;

    public BusinessClock(Clock clock, LoansProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    /** At the precision PostgreSQL's {@code timestamptz} keeps, so a stored value is the same when read back. */
    public Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    public LocalDate dateOf(Instant instant) {
        return LocalDate.ofInstant(instant, properties.timeZone());
    }

    public OffsetDateTime localTimeOf(Instant instant) {
        return instant.atZone(properties.timeZone()).toOffsetDateTime();
    }

    /** The first moment after {@code date}. */
    public Instant endOf(LocalDate date) {
        return date.plusDays(1).atStartOfDay(properties.timeZone()).toInstant();
    }
}
