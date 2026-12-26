package com.gopi.payments.loan.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * The amortization schedule: equal instalments, and a last one that is never more than the others and takes up the
 * rounding, so that the principal parts add up to the loan exactly.
 * <p>
 * It uses the same day count as the interest a loan really accrues ({@link Interest}), not the textbook
 * {@code rate / 12}. With {@code rate / 12} a borrower who paid every instalment on time would still owe, or be owed,
 * the difference between 1/12 of a year and the real days; with one rule, paying on time ends at exactly zero.
 * <p>
 * Early in a long loan an instalment is little more than a month's interest, and a longer period can cost more than
 * that. The instalment then pays interest only, and the rest of the interest is carried to the next one, as
 * {@link LoanAccount} does with any payment that is less than the interest.
 */
public final class Schedule {

    private static final BigInteger TWO = BigInteger.TWO;

    private Schedule() {}

    public static List<Instalment> of(LoanTerms terms) {
        return payingOff(terms, levelInstalment(terms));
    }

    /**
     * The smallest amount, in cents, that pays the loan off within the term. Found by trying: whether an amount is
     * enough is decided by the same rows the schedule consists of, with the same rounding, so the two can't disagree.
     * A bisection works because paying more never leaves more owed.
     */
    static BigDecimal levelInstalment(LoanTerms terms) {
        // Enough for certain: the whole loan with the first period's interest, paid at once.
        BigInteger enough = terms.principal().add(Interest.between(terms.principal(), terms.annualRatePercent(),
                terms.startDate(), terms.firstDueDate())).unscaledValue();
        BigInteger tooLittle = BigInteger.ZERO;
        while (enough.subtract(tooLittle).compareTo(BigInteger.ONE) > 0) {
            BigInteger middle = enough.add(tooLittle).divide(TWO);
            if (payingOff(terms, cents(middle)).isEmpty()) {
                tooLittle = middle;
            } else {
                enough = middle;
            }
        }
        return cents(enough);
    }

    /**
     * The rows if {@code amount} is paid on every due date, up to the one that ends the loan; empty if the term isn't
     * long enough for that. There can be fewer rows than the term has months: when the amount is rounded up to a cent,
     * that cent alone can pay off a very small loan, or a very long and expensive one, some months early.
     */
    private static List<Instalment> payingOff(LoanTerms terms, BigDecimal amount) {
        List<Instalment> rows = new ArrayList<>(terms.termMonths());
        BigDecimal balance = terms.principal();
        BigDecimal unpaidInterest = Money.ZERO;
        LocalDate from = terms.startDate();
        for (int number = 1; number <= terms.termMonths(); number++) {
            LocalDate due = terms.dueDate(number);
            BigDecimal interestDue = unpaidInterest
                    .add(Interest.between(balance, terms.annualRatePercent(), from, due));
            BigDecimal paid = amount.min(interestDue.add(balance));
            BigDecimal interest = paid.min(interestDue);
            BigDecimal principal = paid.subtract(interest);
            unpaidInterest = interestDue.subtract(interest);
            balance = balance.subtract(principal);
            rows.add(new Instalment(number, due, (int) ChronoUnit.DAYS.between(from, due), paid, interest, principal,
                    unpaidInterest, balance));
            if (balance.signum() == 0) {
                return List.copyOf(rows);
            }
            from = due;
        }
        return List.of();
    }

    private static BigDecimal cents(BigInteger cents) {
        return new BigDecimal(cents, Money.SCALE);
    }
}
