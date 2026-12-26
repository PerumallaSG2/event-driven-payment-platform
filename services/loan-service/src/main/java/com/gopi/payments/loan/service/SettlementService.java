package com.gopi.payments.loan.service;

import com.gopi.payments.loan.domain.Applied;
import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanPayment;
import com.gopi.payments.loan.domain.LoanPaymentStatus;
import com.gopi.payments.loan.domain.PayoffQuote;
import com.gopi.payments.loan.messaging.InboxRepository;
import com.gopi.payments.loan.messaging.Outcome;
import com.gopi.payments.loan.messaging.PaymentEventsListener;
import com.gopi.payments.loan.repo.LoanPaymentRepository;
import com.gopi.payments.loan.repo.LoanRepository;
import com.gopi.payments.loan.repo.PayoffQuoteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Credits a loan once its payment's money has moved, effectively once. An outcome reaches a payment in one of three
 * ways, and whichever comes first settles it:
 * <ul>
 *   <li>the event on payment.events ({@link #on});</li>
 *   <li>the same event, if it came before we knew payment-api's id ({@link #submitted} finds it in the inbox);</li>
 *   <li>asking payment-api, if no event came at all ({@link #settle}).</li>
 * </ul>
 * Locks are always taken in the order payment-api payment, loan.
 */
@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);

    private final InboxRepository inbox;
    private final LoanRepository loans;
    private final LoanPaymentRepository payments;
    private final PayoffQuoteRepository quotes;
    private final BusinessClock clock;

    public SettlementService(InboxRepository inbox, LoanRepository loans, LoanPaymentRepository payments,
                             PayoffQuoteRepository quotes, BusinessClock clock) {
        this.inbox = inbox;
        this.loans = loans;
        this.payments = payments;
        this.quotes = quotes;
        this.clock = clock;
    }

    /**
     * An outcome event. If no loan payment has this id, it is somebody else's payment, or ours with the HTTP response
     * still on its way; either way the inbox row is all there is to do.
     */
    @Transactional
    public void on(UUID eventId, Outcome outcome) {
        inbox.lockPayment(outcome.paymentId());
        if (!inbox.markHandled(eventId, PaymentEventsListener.TOPIC, outcome)) {
            return;
        }
        payments.findByPlatformId(outcome.paymentId()).ifPresent(p -> apply(p, outcome));
    }

    /** payment-api accepted the payment under this id. Its outcome may already be in the inbox. */
    @Transactional
    public void submitted(UUID loanPaymentId, UUID platformPaymentId, Instant nextCheck) {
        inbox.lockPayment(platformPaymentId);
        if (!payments.submitted(loanPaymentId, platformPaymentId, nextCheck)) {
            return;   // another worker recorded it first
        }
        inbox.outcomeOf(platformPaymentId)
                .ifPresent(outcome -> apply(payments.find(loanPaymentId).orElseThrow(), outcome));
    }

    /** payment-api's own answer about a payment whose event never came. */
    @Transactional
    public void settle(UUID loanPaymentId, Outcome outcome) {
        inbox.lockPayment(outcome.paymentId());
        apply(payments.find(loanPaymentId).orElseThrow(), outcome);
    }

    private void apply(LoanPayment found, Outcome outcome) {
        Loan loan = loans.lock(found.loanId()).orElseThrow();
        // Safe to trust: every caller holds this payment's lock, and only they settle it.
        if (found.status() != LoanPaymentStatus.SUBMITTED) {
            log.info("Ignoring {} for loan payment {}: already {}", outcome, found.id(), found.status());
            return;
        }
        Instant now = clock.now();
        if (!outcome.completed()) {
            log.info("Loan payment {} failed: {}; loan {} is unchanged", found.id(), outcome.reason(), loan.id());
            payments.fail(found.id(), outcome.reason(), now);
            return;
        }
        // No other payment was applied since this one was accepted (one in flight per loan), so the balance is the
        // one it was checked against, and it can't be an overpayment now.
        Applied applied;
        if (found.payoffQuoteId() == null) {
            applied = loan.account().pay(found.amount(), found.effectiveDate());
        } else {
            PayoffQuote quote = quotes.find(found.payoffQuoteId(), loan.id()).orElseThrow();
            applied = loan.account().pay(found.amount(), quote.goodThrough(), quote.quotedOn());
            if (!applied.after().closed()) {
                throw new IllegalStateException("payoff " + found.id() + " did not close loan " + loan.id());
            }
        }
        loans.apply(loan, applied, found.effectiveDate());
        payments.complete(found.id(), applied.allocation(), now);
    }
}
