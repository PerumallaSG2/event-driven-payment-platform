package com.gopi.payments.loan.submission;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Settings that could take a payment twice are refused, which stops the app at startup. */
class SubmissionPropertiesTest {

    @Test
    void theDefaultsOfApplicationPropertiesAreFine() {
        SubmissionProperties defaults = with(Duration.ofMinutes(1), Duration.ofHours(20));

        assertThat(defaults.window()).isEqualTo(Duration.ofHours(20));
    }

    /** Connect and read timeout together are 12 s. */
    @Test
    void theLeaseMustBeLongerThanARequestCanTake() {
        assertThatThrownBy(() -> with(Duration.ofSeconds(12), Duration.ofHours(20)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loans.submission.lease");
        assertThat(with(Duration.ofSeconds(13), Duration.ofHours(20)).lease()).isEqualTo(Duration.ofSeconds(13));
    }

    @Test
    void theWindowMustEndBeforePaymentApiForgetsTheKey() {
        for (Duration window : new Duration[] {Duration.ofHours(24), Duration.ofHours(23).plusMinutes(59)}) {
            assertThatThrownBy(() -> with(Duration.ofMinutes(1), window))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("loans.submission.window");
        }
        assertThat(with(Duration.ofMinutes(1), Duration.ofHours(23)).window()).isEqualTo(Duration.ofHours(23));
    }

    private static SubmissionProperties with(Duration lease, Duration window) {
        return new SubmissionProperties(URI.create("http://localhost:8081"), Duration.ofSeconds(2),
                Duration.ofSeconds(10), 50, lease, Duration.ofSeconds(2), Duration.ofMinutes(5), window,
                Duration.ofMinutes(15));
    }
}
