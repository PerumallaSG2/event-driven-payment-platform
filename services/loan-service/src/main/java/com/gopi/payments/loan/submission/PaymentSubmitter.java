package com.gopi.payments.loan.submission;

import com.gopi.payments.loan.domain.LoanPaymentStatus;
import com.gopi.payments.loan.messaging.Outcome;
import com.gopi.payments.loan.repo.Claim;
import com.gopi.payments.loan.repo.LoanPaymentRepository;
import com.gopi.payments.loan.service.BusinessClock;
import com.gopi.payments.loan.service.SettlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Hands accepted payments to payment-api, and asks about submitted ones that got no outcome event. Each payment is
 * claimed (its own statement), sent (no transaction, no lock), and the answer recorded. A crash at any point is
 * harmless: the claim runs out, and the same request with the same Idempotency-Key gives the same payment.
 * <p>
 * That holds only while payment-api remembers the key. After {@code loans.submission.window} a payment is not sent
 * again: it FAILS if no request ever reached payment-api, and otherwise is UNKNOWN, which keeps the loan blocked until a
 * person has looked. Guessing would either lose a payment or take the money twice.
 */
@Component
public class PaymentSubmitter {

    public static final String REJECTED = "PAYMENT_API_REJECTED";
    public static final String UNREACHABLE = "PAYMENT_API_UNREACHABLE";
    /** payment-api: this key was already used with another body, so a payment for it exists. */
    private static final int KEY_REUSED = 422;

    private static final Logger log = LoggerFactory.getLogger(PaymentSubmitter.class);

    private final LoanPaymentRepository payments;
    private final SettlementService settlement;
    private final PaymentApiClient paymentApi;
    private final BusinessClock clock;
    private final SubmissionProperties properties;

    public PaymentSubmitter(LoanPaymentRepository payments, SettlementService settlement, PaymentApiClient paymentApi,
                            BusinessClock clock, SubmissionProperties properties) {
        this.payments = payments;
        this.settlement = settlement;
        this.paymentApi = paymentApi;
        this.clock = clock;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${loans.submission.poll-interval:PT0.5S}")
    public void scheduledRun() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Submission run failed; due payments are picked up next run: {}", e.toString());
        }
    }

    /** Handles the due payments, at most a batch; returns how many. */
    public int runOnce() {
        int handled = 0;
        while (handled < properties.batchSize()) {
            Instant now = clock.now();
            Optional<Claim> claim = payments.claimNext(now, now.plus(properties.lease()));
            if (claim.isEmpty()) {
                break;
            }
            handled++;
            try {
                handle(claim.get());
            } catch (RuntimeException e) {   // one payment must not stop the others
                log.warn("Loan payment {} not handled; due again after {}: {}", claim.get().id(), properties.lease(),
                        e.toString());
            }
        }
        return handled;
    }

    private void handle(Claim claim) {
        if (claim.status() == LoanPaymentStatus.SUBMITTED) {
            checkStatus(claim);
        } else if (windowIsOver(claim)) {
            giveUp(claim, "not confirmed within " + properties.window());
        } else {
            submit(claim);
        }
    }

    private void submit(Claim claim) {
        switch (paymentApi.submit(claim.id(), claim.requestBody())) {
            case SubmitResult.Accepted a -> settlement.submitted(claim.id(), a.paymentId(),
                    clock.now().plus(properties.statusCheckInterval()));
            case SubmitResult.Rejected r when r.status() == KEY_REUSED || claim.maybeSentBefore() -> {
                log.error("Loan payment {}: payment-api refused it but may have it from an earlier request ({}); "
                        + "a person has to look", claim.id(), r.detail());
                payments.unknown(claim, r.detail());
            }
            case SubmitResult.Rejected r -> {
                log.warn("Loan payment {} rejected by payment-api: {}", claim.id(), r.detail());
                payments.refused(claim, REJECTED, r.detail(), clock.now());
            }
            case SubmitResult.NotReached n -> retry(claim, n.detail(), true);
            case SubmitResult.InDoubt d -> retry(claim, d.detail(), false);
        }
    }

    private void retry(Claim claim, String error, boolean neverReached) {
        Duration delay = delayAfter(claim.attempts());
        log.warn("Loan payment {} not submitted (attempt {}), trying again in {}: {}", claim.id(), claim.attempts(),
                delay, error);
        payments.retryLater(claim, clock.now().plus(delay), error, neverReached);
    }

    private void checkStatus(Claim claim) {
        Optional<Outcome> outcome = paymentApi.outcomeOf(claim.platformPaymentId());
        if (outcome.isPresent()) {
            log.warn("Loan payment {}: no event came, payment-api says {}", claim.id(), outcome.get());
            settlement.settle(claim.id(), outcome.get());
        } else {
            payments.retryLater(claim, clock.now().plus(properties.statusCheckInterval()), "no outcome yet", false);
        }
    }

    private boolean windowIsOver(Claim claim) {
        Instant start = claim.maybeSentBefore() ? claim.firstSentAt() : claim.createdAt();
        return !claim.claimedAt().isBefore(start.plus(properties.window()));
    }

    private void giveUp(Claim claim, String why) {
        if (claim.maybeSentBefore()) {
            log.error("Loan payment {} {}: payment-api may have it; a person has to look", claim.id(), why);
            payments.unknown(claim, why);
        } else {
            log.error("Loan payment {} {}: payment-api was never reached; failing it", claim.id(), why);
            payments.refused(claim, UNREACHABLE, why, clock.now());
        }
    }

    /** retry-delay, doubled per attempt, at most max-retry-delay. */
    private Duration delayAfter(int attempts) {
        Duration delay = properties.retryDelay().multipliedBy(1L << Math.min(attempts - 1, 20));
        return delay.compareTo(properties.maxRetryDelay()) < 0 ? delay : properties.maxRetryDelay();
    }
}
