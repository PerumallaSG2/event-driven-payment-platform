package com.gopi.payments.loan.submission;

import com.gopi.payments.loan.messaging.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.UUID;

/**
 * payment-api over HTTP. One call is one request; whether and when to repeat it is up to {@link PaymentSubmitter}.
 * Failures are results, not exceptions.
 */
@Component
public class PaymentApiClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentApiClient.class);

    private final SubmissionProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public PaymentApiClient(SubmissionProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /** {@code POST /payments}. Safe to repeat with the same key and body while payment-api remembers the key (24 h). */
    public SubmitResult submit(UUID idempotencyKey, String body) {
        HttpRequest post = HttpRequest.newBuilder(uri("/payments"))
                .timeout(properties.readTimeout())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Idempotency-Key", idempotencyKey.toString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(post, HttpResponse.BodyHandlers.ofString());
        } catch (HttpConnectTimeoutException | ConnectException e) {
            return new SubmitResult.NotReached(e.toString());
        } catch (IOException e) {   // includes a read timeout: payment-api may have taken it
            return new SubmitResult.InDoubt(e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new SubmitResult.InDoubt("interrupted");
        }
        int status = response.statusCode();
        String detail = status + " " + response.body();
        if (status == 200 || status == 201) {
            return paymentId(response.body()).<SubmitResult>map(SubmitResult.Accepted::new)
                    .orElseGet(() -> new SubmitResult.InDoubt("no paymentId in " + detail));
        }
        // 408, 409, 425 and 429 mean "not now"; every other 4xx would come back the same.
        boolean permanent = status >= 400 && status < 500
                && status != 408 && status != 409 && status != 425 && status != 429;
        return permanent ? new SubmitResult.Rejected(status, detail) : new SubmitResult.InDoubt(detail);
    }

    /** {@code GET /payments/{id}}: the outcome, or empty when there is none yet or payment-api gave no usable answer. */
    public Optional<Outcome> outcomeOf(UUID paymentId) {
        HttpRequest get = HttpRequest.newBuilder(uri("/payments/" + paymentId))
                .timeout(properties.readTimeout())
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = http.send(get, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("payment-api answered {} for payment {}", response.statusCode(), paymentId);
                return Optional.empty();
            }
            JsonNode payment = mapper.readTree(response.body());
            return switch (text(payment, "status")) {
                case "COMPLETED" -> Optional.of(Outcome.completed(paymentId));
                case "FAILED" -> Optional.of(Outcome.failed(paymentId, text(payment, "failureReason")));
                case null, default -> Optional.empty();   // CREATED or PENDING_REVIEW
            };
        } catch (IOException | JacksonException e) {
            log.warn("Could not ask payment-api about payment {}: {}", paymentId, e.toString());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private Optional<UUID> paymentId(String body) {
        try {
            return Optional.of(UUID.fromString(text(mapper.readTree(body), "paymentId")));
        } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private URI uri(String path) {
        return properties.paymentApiUrl().resolve(path);
    }
}
