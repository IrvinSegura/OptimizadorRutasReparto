package com.irvinsegura.routeplanner.integrations.domain.model;

import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.InvalidIntegrationException;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Webhooks: where an organization wants to hear about its deliveries, what it hears and how each message is signed
 * and retried.
 */
public final class Webhooks {

    /** Every signing secret starts with it. */
    public static final String SECRET_MARK = "whsec_";

    static final int MAX_URL = 500;
    static final int MAX_DESCRIPTION = 120;
    static final int MAX_ERROR = 300;

    /**
     * Waits after each failed attempt; once they run out (about 21 hours after the first one) the delivery fails.
     */
    static final List<Duration> RETRY_WAITS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(6), Duration.ofHours(12));

    private Webhooks() {
    }

    /** What an endpoint can hear about. */
    public enum EventType {
        /** An order reached the customer, whole or in part. */
        ORDER_DELIVERED("order.delivered"),
        /** An order did not reach the customer: the stop failed or the customer rejected it. */
        ORDER_FAILED("order.failed"),
        ROUTE_STARTED("route.started"),
        ROUTE_COMPLETED("route.completed"),
        /** The estimate for a stop misses every window the customer receives in. */
        STOP_RUNNING_LATE("stop.running_late"),
        /** Sent on demand to check an endpoint; nobody subscribes to it. */
        PING("ping");

        private final String value;

        EventType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static EventType of(String value) {
            return Arrays.stream(values()).filter(type -> type.value.equals(value) && type != PING).findFirst()
                    .orElseThrow(() -> new InvalidIntegrationException("INVALID_EVENT", "Unknown event " + value));
        }
    }

    /**
     * @param secret encrypted at rest; plain only in memory, to sign with
     */
    public record Endpoint(UUID id, URI url, String description, Set<EventType> events, String secret, boolean active,
            UUID createdBy, Instant createdAt, Instant updatedAt) {

        public Endpoint {
            events = Set.copyOf(events);
        }

        public static Endpoint create(URI url, String description, Collection<EventType> events, String secret,
                UUID createdBy, Instant now) {
            return new Endpoint(UUID.randomUUID(), url, cleanDescription(description), checkedEvents(events), secret,
                    true, createdBy, now, now);
        }

        public Endpoint changed(URI newUrl, String newDescription, Collection<EventType> newEvents, boolean nowActive,
                Instant now) {
            return new Endpoint(id, newUrl, cleanDescription(newDescription), checkedEvents(newEvents), secret,
                    nowActive, createdBy, createdAt, now);
        }

        public Endpoint withSecret(String newSecret, Instant now) {
            return new Endpoint(id, url, description, events, newSecret, active, createdBy, createdAt, now);
        }
    }

    /** A new signing secret: 256 random bits. */
    public static String newSecret() {
        return SECRET_MARK + SecretTokens.generate();
    }

    public enum DeliveryStatus { PENDING, SUCCEEDED, FAILED }

    /**
     * One event for one endpoint.
     *
     * @param eventId the same every time the same thing happens, so a replayed event queues nothing twice
     * @param payload the JSON body, as sent
     * @param nextAttemptAt only while pending
     * @param responseStatus of the last attempt; null when no answer came
     */
    public record Delivery(UUID id, UUID endpointId, UUID eventId, EventType eventType, String payload,
            DeliveryStatus status, int attempts, Instant nextAttemptAt, Integer responseStatus, String lastError,
            Instant createdAt, Instant updatedAt, Instant deliveredAt) {

        public static Delivery queue(UUID endpointId, UUID eventId, EventType type, String payload, Instant now) {
            return new Delivery(UUID.randomUUID(), endpointId, eventId, type, payload, DeliveryStatus.PENDING, 0, now,
                    null, null, now, now, null);
        }
    }

    /**
     * When to try a delivery again after its n-th failed attempt (counting from 1); empty once the waits run out.
     */
    public static Optional<Instant> retryAfter(int attempts, Instant now) {
        if (attempts < 1 || attempts > RETRY_WAITS.size()) {
            return Optional.empty();
        }
        return Optional.of(now.plus(RETRY_WAITS.get(attempts - 1)));
    }

    /** At most {@value #MAX_ERROR} characters, for the delivery's history. */
    public static String shortError(String error) {
        if (error == null || error.isBlank()) {
            return null;
        }
        String flat = error.strip().replaceAll("\\s+", " ");
        return flat.length() <= MAX_ERROR ? flat : flat.substring(0, MAX_ERROR - 1) + "…";
    }

    /**
     * The value of the X-Webhook-Signature header: {@code t=<unix seconds>,v1=<hex HMAC-SHA256>} over
     * {@code <unix seconds>.<body>}. The receiver recomputes it with its secret and rejects old timestamps, so a
     * captured message cannot be replayed later.
     */
    public static String signature(String secret, Instant at, String body) {
        long seconds = at.getEpochSecond();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((seconds + "." + body).getBytes(StandardCharsets.UTF_8));
            return "t=" + seconds + ",v1=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is required on every Java platform", e);
        }
    }

    /**
     * Checks a URL an organization gives: absolute, HTTPS (plain HTTP only where the platform allows it, e.g.
     * locally), with a host and no credentials in it.
     */
    public static URI checkedUrl(String value, boolean allowHttp) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_URL) {
            throw new InvalidIntegrationException("INVALID_WEBHOOK_URL", "Give a URL of up to " + MAX_URL
                    + " characters");
        }
        URI url;
        try {
            url = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw new InvalidIntegrationException("INVALID_WEBHOOK_URL", "That is not a valid URL");
        }
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase();
        if (!scheme.equals("https") && !(allowHttp && scheme.equals("http"))) {
            throw new InvalidIntegrationException("INVALID_WEBHOOK_URL", "The URL must start with https://");
        }
        if (url.getHost() == null || url.getHost().isBlank() || url.getRawUserInfo() != null
                || url.getRawFragment() != null) {
            throw new InvalidIntegrationException("INVALID_WEBHOOK_URL",
                    "The URL needs a host, and no user, password or #fragment");
        }
        return url;
    }

    /**
     * Addresses a webhook must never reach: this machine, private and link-local networks (cloud metadata lives at
     * 169.254.169.254) and the like, so an organization cannot use the platform to call into its network.
     */
    public static boolean isPrivate(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet6Address) {
            return isPrivateIpv6(bytes);
        }
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        return first == 0                                       // "this network", 0.0.0.0/8
                || first == 100 && (second & 0xC0) == 64        // carrier-grade NAT, 100.64.0.0/10
                || first == 192 && second == 0 && bytes[2] == 0 // IETF protocol assignments, 192.0.0.0/24
                || first == 198 && (second & 0xFE) == 18        // benchmarking, 198.18.0.0/15
                || first >= 240;                                // reserved and broadcast, 240.0.0.0/4
    }

    // Java already turns ::ffff:a.b.c.d into an IPv4 address; these other forms carry or translate to one, so an
    // address such as 64:ff9b::a9fe:a9fe would reach 169.254.169.254 through a NAT64 gateway
    private static boolean isPrivateIpv6(byte[] bytes) {
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        boolean leadingZeros = true;
        for (int i = 0; i < 12; i++) {
            leadingZeros &= bytes[i] == 0;
        }
        return (first & 0xFE) == 0xFC                                       // unique local, fc00::/7
                || leadingZeros                                             // IPv4-compatible, ::/96
                || first == 0x00 && second == 0x64 && (bytes[2] & 0xFF) == 0xFF
                        && (bytes[3] & 0xFF) == 0x9B                        // NAT64, 64:ff9b::/32
                || first == 0x20 && second == 0x02                          // 6to4, 2002::/16
                || first == 0x20 && second == 0x01 && bytes[2] == 0 && bytes[3] == 0; // Teredo, 2001::/32
    }

    /** Checks the events an endpoint subscribes to: at least one, never the ping. */
    static Set<EventType> checkedEvents(Collection<EventType> events) {
        if (events == null || events.isEmpty() || events.contains(EventType.PING)) {
            throw new InvalidIntegrationException("INVALID_EVENT", "Choose at least one event");
        }
        return EnumSet.copyOf(events);
    }

    static String cleanDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String clean = description.strip();
        if (clean.length() > MAX_DESCRIPTION) {
            throw new InvalidIntegrationException("INVALID_DESCRIPTION", "Describe it in up to " + MAX_DESCRIPTION
                    + " characters");
        }
        return clean;
    }
}
