package com.gopi.payments.loan.service;

import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanPayment;
import com.gopi.payments.loan.domain.LoanPaymentStatus;
import com.gopi.payments.loan.domain.LoanStatus;
import com.gopi.payments.loan.domain.OverpaymentException;
import com.gopi.payments.loan.domain.PayoffQuote;
import com.gopi.payments.loan.repo.LoanPaymentRepository;
import com.gopi.payments.loan.repo.LoanRepository;
import com.gopi.payments.loan.repo.PayoffQuoteRepository;
import com.gopi.payments.loan.submission.PaymentRequests;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Accepts loan payments. Accepting only stores the payment as PENDING; {@code PaymentSubmitter} sends it to
 * payment-api and {@link SettlementService} credits the loan once the money has moved.
 * <p>
 * The Idempotency-Key means the same as in payment-api: the same request is replayed, another request gets 422, and one
 * still being processed 409. It is simpler here because accepting a payment is a single transaction: the key is a
 * unique column of the payment, so both exist or neither does, and there is no half-finished claim to take over. The
 * key is remembered for as long as the payment, not for 24 h.
 */
@Service
public class LoanPaymentService {

    static final int MAX_KEY_LENGTH = 255;

    public record Accepted(LoanPayment payment, boolean replayed) {}

    private final LoanRepository loans;
    private final LoanPaymentRepository payments;
    private final PayoffQuoteRepository quotes;
    private final PaymentRequests requests;
    private final BusinessClock clock;

    public LoanPaymentService(LoanRepository loans, LoanPaymentRepository payments, PayoffQuoteRepository quotes,
                              PaymentRequests requests, BusinessClock clock) {
        this.loans = loans;
        this.payments = payments;
        this.quotes = quotes;
        this.requests = requests;
        this.clock = clock;
    }

    /** @param payoffQuoteId the quote this payment pays, or null for an ordinary payment */
    @Transactional
    public Accepted accept(UUID loanId, String key, BigDecimal requestedAmount, UUID payoffQuoteId) {
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw new InvalidLoanRequestException(
                    "Idempotency-Key must be 1-" + MAX_KEY_LENGTH + " characters and not blank");
        }
        if (!payments.tryLockKey(key)) {
            throw new IdempotencyKeyInFlightException();
        }
        BigDecimal amount = requestedAmount.setScale(2, RoundingMode.UNNECESSARY);   // the API rejects more decimals
        Optional<LoanPayment> existing = payments.findByKey(key);
        if (existing.isPresent()) {
            LoanPayment p = existing.get();
            boolean sameRequest = p.loanId().equals(loanId) && p.amount().equals(amount)
                    && Objects.equals(p.payoffQuoteId(), payoffQuoteId);
            if (!sameRequest) {
                throw new IdempotencyKeyReusedException();
            }
            return new Accepted(p, true);
        }

        Loan loan = loans.lock(loanId).orElseThrow(() -> new LoanNotFoundException(loanId));
        if (loan.status() == LoanStatus.CLOSED) {
            throw new LoanClosedException(loanId);
        }
        payments.inFlight(loanId).ifPresent(p -> {
            throw new PaymentInFlightException(loanId, p);
        });

        Instant now = clock.now();
        LocalDate effectiveDate = effectiveDate(now, loan);
        if (payoffQuoteId == null) {
            BigDecimal payoff = loan.account().owedOn(effectiveDate).payoff();
            if (amount.compareTo(payoff) > 0) {
                throw new OverpaymentException(amount, payoff);
            }
        } else {
            requireUsable(quotes.find(payoffQuoteId, loanId)
                    .orElseThrow(() -> new PayoffQuoteNotFoundException(payoffQuoteId)), loan, amount, now);
        }

        LoanPayment payment = new LoanPayment(UUID.randomUUID(), loanId, amount, effectiveDate, payoffQuoteId,
                LoanPaymentStatus.PENDING, null, null, null, now, null);
        payments.insert(payment, key, requests.bodyFor(loan, payment));
        return new Accepted(payment, false);
    }

    @Transactional(readOnly = true)
    public List<LoanPayment> list(UUID loanId) {
        if (loans.find(loanId).isEmpty()) {
            throw new LoanNotFoundException(loanId);
        }
        return payments.byLoan(loanId);
    }

    /**
     * The day the payment is made, not the day it settles: a borrower who pays in time isn't charged for a review that
     * takes until tomorrow. Never before the last applied payment, should another instance's clock be behind.
     */
    private LocalDate effectiveDate(Instant now, Loan loan) {
        LocalDate today = clock.dateOf(now);
        LocalDate accruedThrough = loan.account().accruedThrough();
        return today.isBefore(accruedThrough) ? accruedThrough : today;
    }

    private static void requireUsable(PayoffQuote quote, Loan loan, BigDecimal amount, Instant now) {
        if (!now.isBefore(quote.expiresAt())) {
            throw new PayoffQuoteNotUsableException("Payoff quote " + quote.id() + " was good through "
                    + quote.goodThrough() + "; ask for a new one");
        }
        if (quote.loanVersion() != loan.version()) {
            throw new PayoffQuoteNotUsableException("The loan was paid on since payoff quote " + quote.id()
                    + " was made; ask for a new one");
        }
        if (amount.compareTo(quote.amount()) != 0) {
            throw new PayoffQuoteAmountException("Payoff quote " + quote.id() + " is for "
                    + quote.amount().toPlainString() + ", not " + amount.toPlainString());
        }
    }
}
