package com.irvinsegura.routeplanner.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * A business's endpoint for webhooks, on a free local port: keeps every post it gets and answers with whatever status
 * the test sets.
 */
public final class WebhookReceiver implements AutoCloseable {

    /** @param headers lower-case names */
    public record Received(String path, Map<String, String> headers, String body) {

        public String header(String name) {
            return headers.get(name.toLowerCase());
        }

        /** What a receiver does: recompute the signature over the timestamp it was sent with, and check it is fresh. */
        public void assertSignedWith(String secret) {
            assertSignedWith(secret, Clock.systemUTC());
        }

        /** The same, with freshness read on the application's clock when a test moves it. */
        public void assertSignedWith(String secret, Clock clock) {
            String signature = header("X-Webhook-Signature");
            assertThat(signature).matches("t=\\d+,v1=[0-9a-f]{64}");
            long seconds = Long.parseLong(signature.substring(2, signature.indexOf(',')));
            Instant now = clock.instant();
            assertThat(Instant.ofEpochSecond(seconds)).isBetween(now.minusSeconds(60), now);
            assertThat(signature).isEqualTo(Webhooks.signature(secret, Instant.ofEpochSecond(seconds), body));
        }
    }

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile int status = 200;

    public WebhookReceiver() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (InputStream body = exchange.getRequestBody()) {
                Map<String, String> headers = new java.util.HashMap<>();
                exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(),
                        String.join(",", values)));
                received.add(new Received(exchange.getRequestURI().getPath(), headers,
                        new String(body.readAllBytes(), StandardCharsets.UTF_8)));
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    public String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    public void answerWith(int newStatus) {
        status = newStatus;
    }

    public List<Received> received() {
        return List.copyOf(received);
    }

    /** Waits up to the timeout for a post that matches; fails the test otherwise. */
    public Received await(Predicate<Received> matching, Duration timeout) throws InterruptedException {
        Instant until = Instant.now().plus(timeout);
        while (Instant.now().isBefore(until)) {
            for (Received post : received) {
                if (matching.test(post)) {
                    return post;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("No matching webhook within " + timeout + "; got " + received);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
