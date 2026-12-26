package com.gopi.payments.loan;

import static org.assertj.core.api.Assertions.assertThat;

import com.gopi.payments.loan.messaging.PaymentEventsListener;
import com.gopi.payments.loan.submission.PaymentSubmitter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Shared setup for the loan tests over real HTTP, PostgreSQL and Kafka. The test plays the saga (payment.events in),
 * {@link #PAYMENT_API} plays payment-api, and {@link #clock} only moves when a test moves it. The scheduled worker is
 * effectively off; tests call {@link PaymentSubmitter#runOnce()}. Classes share the database, so every test makes its
 * own loan and only looks at that one.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = LoanTestSupport.TEST_PROPERTIES)
@Import({PostgresTestcontainer.class, KafkaTestcontainer.class, MutableClock.Config.class})
abstract class LoanTestSupport {

    static final String TEST_PROPERTIES = "loans.submission.poll-interval=PT1H\nloans.submission.read-timeout=PT1S";
    protected static final Duration WITHIN = Duration.ofSeconds(30);
    protected static final PaymentApiStub PAYMENT_API = PaymentApiStub.start();

    @DynamicPropertySource
    static void paymentApiUrl(DynamicPropertyRegistry registry) {
        registry.add("loans.submission.payment-api-url", () -> PAYMENT_API.baseUrl().toString());
    }

    record Reply(HttpStatusCode status, HttpHeaders headers, String body) {}

    @LocalServerPort protected int port;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected KafkaContainer kafka;
    @Autowired protected MutableClock clock;
    @Autowired protected PaymentSubmitter submitter;

    protected KafkaProducer<String, String> producer;

    @BeforeEach
    void connect() {
        clock.set(MutableClock.START);
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @AfterEach
    void close() {
        producer.close();
    }

    // --- loans ---

    /** 12,000.00 at 9 % over 6 months from 2026-12-31, first due 2027-01-31: the example of docs/loan-service.md. */
    protected static Map<String, Object> loanBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("borrowerAccountId", UUID.randomUUID().toString());
        body.put("servicingAccountId", UUID.randomUUID().toString());
        body.put("currency", "USD");
        body.put("principal", "12000.00");
        body.put("annualRatePercent", "9");
        body.put("termMonths", 6);
        body.put("firstDueDate", "2027-01-31");
        return body;
    }

    protected String createLoan() {
        Reply reply = post("/loans", null, loanBody());
        assertThat(reply.status()).as(reply.body()).isEqualTo(HttpStatus.CREATED);
        return json(reply).get("loanId").asString();
    }

    protected JsonNode loan(String loanId) {
        return json(get("/loans/" + loanId));
    }

    // --- payments ---

    protected Reply pay(String loanId, String amount) {
        return pay(loanId, UUID.randomUUID().toString(), Map.of("amount", amount));
    }

    protected Reply pay(String loanId, String key, Map<String, Object> body) {
        return post("/loans/" + loanId + "/payments", key, body);
    }

    protected UUID accepted(Reply reply) {
        assertThat(reply.status()).as(reply.body()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(json(reply).get("paymentId").asString());
    }

    /** Accepts a payment, submits it to the stub, and reports it completed. */
    protected UUID payAndComplete(String loanId, String amount) {
        UUID payment = accepted(pay(loanId, amount));
        submitter.runOnce();
        complete(payment);
        await(() -> "COMPLETED".equals(status(payment)));
        return payment;
    }

    protected void complete(UUID loanPaymentId) {
        UUID id = PAYMENT_API.idFor(loanPaymentId);
        event(UUID.randomUUID(), id, "PaymentCompleted", "{\"paymentId\":\"" + id + "\"}");
    }

    protected void fail(UUID loanPaymentId, String reason) {
        UUID id = PAYMENT_API.idFor(loanPaymentId);
        event(UUID.randomUUID(), id, "PaymentFailed", "{\"paymentId\":\"" + id + "\",\"reason\":\"" + reason + "\"}");
    }

    protected String status(UUID loanPaymentId) {
        return jdbc.queryForObject("SELECT status FROM loan_payments WHERE id = ?", String.class, loanPaymentId);
    }

    protected JsonNode payment(String loanId, UUID loanPaymentId) {
        for (JsonNode p : json(get("/loans/" + loanId + "/payments"))) {
            if (loanPaymentId.toString().equals(p.get("paymentId").asString())) {
                return p;
            }
        }
        throw new AssertionError("no payment " + loanPaymentId + " on loan " + loanId);
    }

    // --- Kafka ---

    protected void event(UUID eventId, UUID paymentId, String type, String value) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(PaymentEventsListener.TOPIC, paymentId.toString(), value);
        record.headers().add("event-id", eventId.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("event-type", type.getBytes(StandardCharsets.UTF_8));
        producer.send(record);
        producer.flush();
    }

    protected boolean inboxed(UUID eventId) {
        return jdbc.queryForObject("SELECT count(*) FROM inbox WHERE event_id = ?", Integer.class, eventId) == 1;
    }

    // --- HTTP ---

    protected Reply post(String path, String key, Object body) {
        return postJson(path, key, objectMapper.writeValueAsString(body));
    }

    protected Reply postJson(String path, String key, String json) {
        RestClient.RequestBodySpec request = http().post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request.body(json).exchange((req, res) -> new Reply(res.getStatusCode(), res.getHeaders(),
                new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    protected Reply get(String path) {
        return http().get().uri(path).exchange((req, res) -> new Reply(res.getStatusCode(), res.getHeaders(),
                new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    protected JsonNode json(Reply reply) {
        return objectMapper.readTree(reply.body());
    }

    protected void assertProblem(Reply reply, int status, String title) {
        assertThat(reply.status().value()).as(reply.body()).isEqualTo(status);
        assertThat(reply.headers().getContentType()).hasToString("application/problem+json");
        if (title != null) {
            assertThat(json(reply).get("title").asString()).isEqualTo(title);
        }
    }

    protected static void assertAmount(JsonNode node, String expected) {
        assertThat(node.decimalValue()).isEqualByComparingTo(expected);
    }

    protected static void await(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(WITHIN);
        while (!condition.getAsBoolean()) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("Condition not met within " + WITHIN);
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private RestClient http() {
        return RestClient.create("http://localhost:" + port);
    }
}
