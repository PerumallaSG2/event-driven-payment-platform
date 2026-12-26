package com.gopi.payments.loan;

import static com.gopi.payments.loan.PaymentApiStub.created;
import static com.gopi.payments.loan.PaymentApiStub.createdButSlow;
import static com.gopi.payments.loan.PaymentApiStub.error;
import static org.assertj.core.api.Assertions.assertThat;

import com.gopi.payments.loan.messaging.Outcome;
import com.gopi.payments.loan.submission.PaymentApiClient;
import com.gopi.payments.loan.submission.SubmissionProperties;
import com.gopi.payments.loan.submission.SubmitResult;
import com.gopi.payments.loan.submission.SubmitResult.Accepted;
import com.gopi.payments.loan.submission.SubmitResult.InDoubt;
import com.gopi.payments.loan.submission.SubmitResult.NotReached;
import com.gopi.payments.loan.submission.SubmitResult.Rejected;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** {@link PaymentApiClient} against {@link PaymentApiStub}: no Spring, no Docker. */
class PaymentApiClientTest {

    private static final Duration READ_TIMEOUT = Duration.ofMillis(500);

    private final PaymentApiStub stub = PaymentApiStub.start();
    private final UUID key = UUID.randomUUID();

    @AfterEach
    void stop() {
        stub.close();
    }

    @Test
    void anAcceptedPaymentGivesItsIdAndARepeatGivesTheSameOne() {
        SubmitResult first = client(stub.baseUrl()).submit(key, "{\"amount\":1.00}");
        SubmitResult second = client(stub.baseUrl()).submit(key, "{\"amount\":1.00}");

        assertThat(first).isEqualTo(new Accepted(stub.idFor(key)));
        assertThat(second).isEqualTo(first);
        assertThat(stub.bodiesFor(key)).containsExactly("{\"amount\":1.00}", "{\"amount\":1.00}");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404, 415, 422})
    void aPermanent4xxIsRejected(int status) {
        stub.next(key, error(status));

        SubmitResult result = client(stub.baseUrl()).submit(key, "{}");

        assertThat(result).isInstanceOf(Rejected.class);
        assertThat(((Rejected) result).status()).isEqualTo(status);
    }

    @ParameterizedTest
    @ValueSource(ints = {409, 429, 500, 503})
    void anAnswerThatMayChangeIsInDoubt(int status) {
        stub.next(key, error(status));

        assertThat(client(stub.baseUrl()).submit(key, "{}")).isInstanceOf(InDoubt.class);
    }

    @Test
    void aTimeoutIsInDoubtBecauseThePaymentMayExist() {
        stub.next(key, createdButSlow(Duration.ofSeconds(3)));

        assertThat(client(stub.baseUrl()).submit(key, "{}")).isInstanceOf(InDoubt.class);
        assertThat(stub.exists(key)).isTrue();
    }

    @Test
    void anUnreadable201IsInDoubt() {
        stub.next(key, created(201, "<html>"), created(201, "{\"status\":\"CREATED\"}"), created(201, ""));

        for (int i = 0; i < 3; i++) {
            assertThat(client(stub.baseUrl()).submit(key, "{}")).isInstanceOf(InDoubt.class);
        }
    }

    @Test
    void aRefusedConnectionWasNeverReached() {
        URI url = stub.baseUrl();
        stub.close();

        assertThat(client(url).submit(key, "{}")).isInstanceOf(NotReached.class);
        assertThat(client(url).outcomeOf(key)).isEmpty();
    }

    @Test
    void onlyAFinalStatusIsAnOutcome() {
        UUID id = UUID.randomUUID();
        PaymentApiClient client = client(stub.baseUrl());

        assertThat(client.outcomeOf(id)).isEmpty();   // 404
        stub.status(id, "CREATED", null);
        assertThat(client.outcomeOf(id)).isEmpty();
        stub.status(id, "PENDING_REVIEW", null);
        assertThat(client.outcomeOf(id)).isEmpty();
        stub.status(id, "COMPLETED", null);
        assertThat(client.outcomeOf(id)).contains(Outcome.completed(id));
        stub.status(id, "FAILED", "INSUFFICIENT_FUNDS");
        assertThat(client.outcomeOf(id)).contains(Outcome.failed(id, "INSUFFICIENT_FUNDS"));
    }

    private static PaymentApiClient client(URI baseUrl) {
        return new PaymentApiClient(new SubmissionProperties(baseUrl, Duration.ofMillis(500), READ_TIMEOUT, 10,
                Duration.ofMinutes(1), Duration.ofSeconds(1), Duration.ofMinutes(1), Duration.ofHours(20),
                Duration.ofMinutes(15)), JsonMapper.builder().build());
    }
}
