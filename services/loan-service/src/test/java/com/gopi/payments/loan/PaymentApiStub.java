package com.gopi.payments.loan;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays payment-api on a JDK {@link HttpServer} (no extra library), with its idempotency: the same key gives the same
 * payment, and another body for it gets 422. Answers can be scripted per key: by default a POST creates the payment
 * and answers 201; {@link #next} replaces the coming answers, with or without creating the payment.
 */
final class PaymentApiStub implements AutoCloseable {

    /** @param creates whether the payment exists afterwards, whatever the answer says */
    record Reply(int status, String body, Duration delay, boolean creates) {}

    record Request(String key, String body) {}

    private static final Reply CREATED =
            new Reply(201, "{\"paymentId\":\"{id}\",\"status\":\"CREATED\"}", Duration.ZERO, true);

    private final HttpServer server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, Deque<Reply>> scripted = new HashMap<>();
    private final Map<String, String> ids = new HashMap<>();
    private final Map<String, String> bodies = new HashMap<>();
    private final Map<String, String> details = new HashMap<>();
    private final List<Request> requests = new ArrayList<>();

    private PaymentApiStub(HttpServer server) {
        this.server = server;
    }

    static PaymentApiStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            PaymentApiStub stub = new PaymentApiStub(server);
            server.createContext("/payments", stub::handle);
            server.setExecutor(stub.pool);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** An error answer; no payment is created. */
    static Reply error(int status) {
        return new Reply(status, "{\"status\":" + status + ",\"title\":\"stub\"}", Duration.ZERO, false);
    }

    /** The payment is created, but the answer comes after {@code delay}, when the client has given up. */
    static Reply createdButSlow(Duration delay) {
        return new Reply(CREATED.status(), CREATED.body(), delay, true);
    }

    static Reply created(int status, String body) {
        return new Reply(status, body, Duration.ZERO, true);
    }

    /** The next answers to POSTs with this key, in order; after them, the default again. */
    synchronized void next(Object key, Reply... replies) {
        scripted.put(key.toString(), new ArrayDeque<>(List.of(replies)));
    }

    /** The id a payment with this key has or will get. */
    synchronized UUID idFor(Object key) {
        return UUID.fromString(ids.computeIfAbsent(key.toString(), k -> UUID.randomUUID().toString()));
    }

    /** What {@code GET /payments/{id}} answers for this payment from now on. */
    synchronized void status(UUID paymentId, String status, String failureReason) {
        details.put(paymentId.toString(), "{\"paymentId\":\"" + paymentId + "\",\"status\":\"" + status
                + "\",\"failureReason\":" + (failureReason == null ? "null" : "\"" + failureReason + "\"") + "}");
    }

    synchronized List<String> bodiesFor(Object key) {
        return requests.stream().filter(r -> r.key().equals(key.toString())).map(Request::body).toList();
    }

    /** Payments that exist for this key: 0 or 1. */
    synchronized boolean exists(Object key) {
        return bodies.containsKey(key.toString());
    }

    URI baseUrl() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @Override
    public void close() {
        server.stop(0);
        pool.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        Reply reply = "POST".equals(exchange.getRequestMethod()) ? post(exchange) : get(exchange);
        try {
            if (!reply.delay().isZero()) {
                Thread.sleep(reply.delay().toMillis());
            }
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // the client gave up (timeout) and closed the connection
        } finally {
            exchange.close();
        }
    }

    private synchronized Reply post(HttpExchange exchange) throws IOException {
        String key = String.valueOf(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(key, body));
        Deque<Reply> script = scripted.get(key);
        Reply reply = script == null || script.isEmpty() ? CREATED : script.pollFirst();
        if (reply.creates()) {
            String first = bodies.putIfAbsent(key, body);
            if (first != null && !first.equals(body)) {
                return error(422);
            }
        }
        return new Reply(reply.status(), reply.body().replace("{id}", idFor(key).toString()), reply.delay(),
                reply.creates());
    }

    private synchronized Reply get(HttpExchange exchange) {
        String path = exchange.getRequestURI().getPath();
        String details = this.details.get(path.substring(path.lastIndexOf('/') + 1));
        return details == null ? error(404) : new Reply(200, details, Duration.ZERO, false);
    }
}
