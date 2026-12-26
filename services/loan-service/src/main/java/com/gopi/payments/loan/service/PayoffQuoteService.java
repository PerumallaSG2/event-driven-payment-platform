package com.gopi.payments.loan.service;

import com.gopi.payments.loan.domain.Interest;
import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanStatus;
import com.gopi.payments.loan.domain.Owed;
import com.gopi.payments.loan.domain.PayoffQuote;
import com.gopi.payments.loan.repo.LoanPaymentRepository;
import com.gopi.payments.loan.repo.LoanRepository;
import com.gopi.payments.loan.repo.PayoffQuoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Quotes the exact amount that closes a loan. The amount holds for every day up to the good-through date, because it
 * already includes the interest up to then. Refused while a payment is in flight: the balance to quote isn't known.
 */
@Service
public class PayoffQuoteService {

    private final LoanRepository loans;
    private final LoanPaymentRepository payments;
    private final PayoffQuoteRepository quotes;
    private final BusinessClock clock;
    private final LoansProperties properties;

    public PayoffQuoteService(LoanRepository loans, LoanPaymentRepository payments, PayoffQuoteRepository quotes,
                              BusinessClock clock, LoansProperties properties) {
        this.loans = loans;
        this.payments = payments;
        this.quotes = quotes;
        this.clock = clock;
        this.properties = properties;
    }

    @Transactional
    public PayoffQuote quote(UUID loanId, LocalDate goodThrough) {
        Loan loan = loans.lock(loanId).orElseThrow(() -> new LoanNotFoundException(loanId));
        if (loan.status() == LoanStatus.CLOSED) {
            throw new LoanClosedException(loanId);
        }
        payments.inFlight(loanId).ifPresent(p -> {
            throw new PaymentInFlightException(loanId, p);
        });
        Instant now = clock.now();
        LocalDate today = clock.dateOf(now);
        LocalDate latest = today.plusDays(properties.maxQuoteDays());
        if (goodThrough.isBefore(today) || goodThrough.isAfter(latest)) {
            throw new InvalidLoanRequestException("goodThrough must be from " + today + " to " + latest);
        }
        Owed owed = loan.account().owedOn(goodThrough, today);
        PayoffQuote quote = new PayoffQuote(UUID.randomUUID(), loanId, owed.payoff(), owed.principal(),
                owed.interest(), owed.fees(),
                Interest.perDiem(owed.principal(), loan.account().terms().annualRatePercent()), today, goodThrough,
                clock.endOf(goodThrough), loan.version(), now);
        quotes.insert(quote);
        return quote;
    }
}
