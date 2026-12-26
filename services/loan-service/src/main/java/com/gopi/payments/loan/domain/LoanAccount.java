package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * All the money rules of one loan. Immutable: the numbers are as of the last payment, and {@link #owedOn} works out
 * what is owed on any later date. Nothing accrues by a nightly job, so there is no run to miss or to repeat, and a
 * payment that takes a day to settle can still be credited on the day it was made.
 *
 * @param interest        interest accrued up to {@code accruedThrough} and not paid
 * @param fees            late fees charged and not paid
 * @param received        everything paid so far, whatever it was used for
 * @param accruedThrough  interest is included up to this date
 * @param lateFeesCharged instalments that already had their late fee
 */
public record LoanAccount(LoanTerms terms, List<Instalment> schedule, BigDecimal principal, BigDecimal interest,
                          BigDecimal fees, BigDecimal received, LocalDate accruedThrough,
                          Set<Integer> lateFeesCharged) {

    public LoanAccount {
        schedule = List.copyOf(schedule);
        lateFeesCharged = Set.copyOf(lateFeesCharged);
    }

    public static LoanAccount open(LoanTerms terms) {
        return new LoanAccount(terms, Schedule.of(terms), terms.principal(), Money.ZERO, Money.ZERO, Money.ZERO,
                terms.startDate(), Set.of());
    }

    public Owed owedOn(LocalDate date) {
        return owedOn(date, date);
    }

    /**
     * What is owed with interest up to one date and late fees up to another. They differ only for a payoff quote,
     * which charges interest to its good-through date but no fee that isn't due yet on the day it is made.
     */
    public Owed owedOn(LocalDate interestThrough, LocalDate feesThrough) {
        BigDecimal accrued = Interest.between(principal, terms.annualRatePercent(), accruedThrough, interestThrough);
        List<LateFee> newFees = lateFeesUpTo(feesThrough);
        BigDecimal newFeeTotal = newFees.stream().map(LateFee::amount).reduce(Money.ZERO, BigDecimal::add);
        return new Owed(principal, interest.add(accrued), fees.add(newFeeTotal), newFees);
    }

    public Applied pay(BigDecimal amount, LocalDate date) {
        return pay(amount, date, date);
    }

    /** Applies a payment; more than the payoff is refused with an {@link OverpaymentException}. */
    public Applied pay(BigDecimal amount, LocalDate interestThrough, LocalDate feesThrough) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("payment must be positive: " + amount);
        }
        Owed owed = owedOn(interestThrough, feesThrough);
        if (amount.compareTo(owed.payoff()) > 0) {
            throw new OverpaymentException(amount, owed.payoff());
        }
        Allocation allocation = Allocation.of(amount, owed);
        Set<Integer> charged = new HashSet<>(lateFeesCharged);
        owed.newLateFees().forEach(fee -> charged.add(fee.instalment()));
        LoanAccount after = new LoanAccount(terms, schedule,
                principal.subtract(allocation.principal()),
                owed.interest().subtract(allocation.interest()),
                owed.fees().subtract(allocation.fees()),
                received.add(amount),
                interestThrough.isAfter(accruedThrough) ? interestThrough : accruedThrough,
                charged);
        return new Applied(allocation, after, owed.newLateFees());
    }

    /** Principal is paid last, so once it is zero nothing else is owed either. */
    public boolean closed() {
        return principal.signum() == 0;
    }

    /** Empty when every instalment is covered; a small balance can remain then, from interest on late payments. */
    public Optional<NextDue> nextDue() {
        if (closed()) {
            return Optional.empty();
        }
        BigDecimal due = Money.ZERO;
        for (Instalment i : schedule) {
            due = due.add(i.amount());
            if (due.compareTo(received) > 0) {
                return Optional.of(new NextDue(i.number(), i.dueDate(), due.subtract(received).min(i.amount())));
            }
        }
        return Optional.empty();
    }

    /**
     * What has to be paid today to have no overdue instalment, late fees aside; empty if there is none. An instalment
     * due today isn't overdue yet. Never more than the payoff, which can be less than the instalments of a borrower
     * who paid early before and so owes less interest.
     */
    public Optional<PastDue> pastDueOn(LocalDate date) {
        BigDecimal due = Money.ZERO;
        LocalDate since = null;
        for (Instalment i : schedule) {
            if (!i.dueDate().isBefore(date)) {
                break;
            }
            due = due.add(i.amount());
            if (since == null && due.compareTo(received) > 0) {
                since = i.dueDate();
            }
        }
        if (closed() || since == null) {
            return Optional.empty();
        }
        return Optional.of(new PastDue(due.subtract(received).min(owedOn(date).payoff()), since));
    }

    /**
     * Fees not charged yet for instalments whose grace period ended before {@code date}. An instalment is overdue
     * when everything received is less than everything due so far. Fees are not part of "due" but a payment counts in
     * full even if some of it paid a fee, so an unpaid late fee never makes the next instalment late (no fee on a fee).
     */
    private List<LateFee> lateFeesUpTo(LocalDate date) {
        List<LateFee> result = new ArrayList<>();
        if (closed()) {
            return result;
        }
        BigDecimal due = Money.ZERO;
        for (Instalment i : schedule) {
            LocalDate chargedOn = i.dueDate().plusDays(terms.graceDays() + 1L);
            if (chargedOn.isAfter(date)) {
                break;
            }
            due = due.add(i.amount());
            BigDecimal overdue = due.subtract(received).min(i.amount());
            if (overdue.signum() <= 0 || lateFeesCharged.contains(i.number())) {
                continue;
            }
            BigDecimal amount = Money.round(overdue.multiply(terms.lateFeePercent()).movePointLeft(2));
            if (amount.signum() > 0) {
                result.add(new LateFee(i.number(), amount, chargedOn));
            }
        }
        return result;
    }
}
