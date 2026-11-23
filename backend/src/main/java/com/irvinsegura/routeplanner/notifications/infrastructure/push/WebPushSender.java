package com.irvinsegura.routeplanner.notifications.infrastructure.push;

import com.irvinsegura.routeplanner.notifications.domain.model.PushSubscription;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushResult;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.push.WebPushCrypto.VapidKeys;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Posts the encrypted notice to the phone's push service (RFC 8030), signed with the server's VAPID key.
 */
public class WebPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(WebPushSender.class);
    // A route change older than this is already on the phone through its sync: the service may drop it
    private static final Duration TIME_TO_LIVE = Duration.ofHours(1);
    // The token is reused for many sends; push services take up to 24 h
    private static final Duration TOKEN_LIFETIME = Duration.ofHours(12);

    private final HttpClient http;
    private final JsonMapper json;
    private final VapidKeys keys;
    private final String subject;
    private final Duration timeout;
    private final Clock clock;

    public WebPushSender(HttpClient http, JsonMapper json, String publicKey, String privateKey, String subject,
            Duration timeout, Clock clock) {
        this.http = http;
        this.json = json;
        this.keys = VapidKeys.of(publicKey, privateKey);
        this.subject = subject;
        this.timeout = timeout;
        this.clock = clock;
    }

    @Override
    public Optional<String> publicKey() {
        return Optional.of(keys.publicKeyBase64());
    }

    @Override
    public PushResult send(PushSubscription subscription, PushMessage message) {
        URI endpoint = URI.create(subscription.endpoint());
        byte[] payload = json.writeValueAsString(Map.of("title", message.title(), "body", message.body(), "tag",
                message.tag())).getBytes(StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("TTL", Long.toString(TIME_TO_LIVE.toSeconds()))
                .header("Urgency", "high")
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("Authorization", WebPushCrypto.vapidAuthorization(endpoint, subject, keys,
                        clock.instant().plus(TOKEN_LIFETIME)))
                .POST(HttpRequest.BodyPublishers.ofByteArray(
                        WebPushCrypto.encrypt(payload, subscription.p256dh(), subscription.auth())))
                .build();
        try {
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status >= 200 && status < 300) {
                return PushResult.SENT;
            }
            if (status == 404 || status == 410) {
                return PushResult.GONE;
            }
            log.warn("Push service {} answered {}", endpoint.getHost(), status);
            return PushResult.FAILED;
        } catch (IOException e) {
            log.warn("Push service {} unreachable: {}", endpoint.getHost(), e.getMessage());
            return PushResult.FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PushResult.FAILED;
        }
    }
}
