package com.gopi.payments.loan.messaging;

import java.util.UUID;

/**
 * How a payment ended, from payment.events or from asking payment-api.
 *
 * @param paymentId payment-api's id
 * @param reason    why it failed; null when completed
 */
public record Outcome(UUID paymentId, boolean completed, String reason) {

    public static Outcome completed(UUID paymentId) {
        return new Outcome(paymentId, true, null);
    }

    public static Outcome failed(UUID paymentId, String reason) {
        return new Outcome(paymentId, false, reason == null ? "UNSPECIFIED" : reason);
    }
}
