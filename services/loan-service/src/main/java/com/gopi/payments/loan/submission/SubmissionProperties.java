package com.gopi.payments.loan.submission;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * {@code loans.submission.*}. The {@code poll-interval} is read by {@link PaymentSubmitter}'s schedule.
 *
 * @param paymentApiUrl       payment-api, e.g. http://localhost:8081
 * @param batchSize           payments handled per run at most
 * @param lease               how long a payment belongs to the worker that took it; longer than one request can take,
 *                            or a second worker would send it while the first still waits
 * @param retryDelay          wait after the first failed attempt; doubles each time
 * @param maxRetryDelay       the longest wait
 * @param window              no re-sending this long after the first send; it and a last request that takes the whole
 *                            lease must fit into the 24 h payment-api remembers a key
 * @param statusCheckInterval how often to ask about a submitted payment without an outcome
 */
@ConfigurationProperties("loans.submission")
public record SubmissionProperties(URI paymentApiUrl, Duration connectTimeout, Duration readTimeout, int batchSize,
                                   Duration lease, Duration retryDelay, Duration maxRetryDelay, Duration window,
                                   Duration statusCheckInterval) {

    /** payment-api's {@code payments.idempotency.ttl}. A key sent again after that creates a second payment. */
    static final Duration PAYMENT_API_KEY_TTL = Duration.ofHours(24);

    /** Settings that could take money twice stop the app from starting. */
    public SubmissionProperties {
        if (lease.compareTo(connectTimeout.plus(readTimeout)) <= 0) {
            throw new IllegalArgumentException("loans.submission.lease (" + lease + ") must be longer than "
                    + "connect-timeout + read-timeout (" + connectTimeout.plus(readTimeout) + ")");
        }
        if (window.plus(lease).compareTo(PAYMENT_API_KEY_TTL) >= 0) {
            throw new IllegalArgumentException("loans.submission.window + lease (" + window.plus(lease)
                    + ") must be shorter than the " + PAYMENT_API_KEY_TTL + " payment-api remembers an "
                    + "Idempotency-Key");
        }
    }
}
