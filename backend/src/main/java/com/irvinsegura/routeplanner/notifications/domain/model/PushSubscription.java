package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidPushSubscriptionException;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Where a driver's phone takes Web Push notices: the browser's push service and the keys to encrypt for it.
 *
 * @param endpoint the push service's URL for this phone; only the browsers' known services are accepted, since the
 *        server posts to it
 * @param p256dh the phone's public key, base64url
 * @param auth the subscription's authentication secret, base64url
 */
public record PushSubscription(UUID deviceId, UUID driverId, String endpoint, String p256dh, String auth) {

    // Chrome, Firefox, Safari and Edge; anything else would let a phone make the server call any address
    private static final List<String> PUSH_SERVICES = List.of("fcm.googleapis.com", "push.services.mozilla.com",
            "push.apple.com", "notify.windows.com");
    private static final String BASE64URL = "[A-Za-z0-9_-]+={0,2}";

    public PushSubscription {
        Objects.requireNonNull(deviceId);
        Objects.requireNonNull(driverId);
        if (endpoint == null || endpoint.length() > 2048 || !knownService(endpoint)) {
            throw new InvalidPushSubscriptionException("The browser's push service is not supported");
        }
        if (p256dh == null || p256dh.length() > 200 || !p256dh.matches(BASE64URL)
                || auth == null || auth.length() > 100 || !auth.matches(BASE64URL)) {
            throw new InvalidPushSubscriptionException("The subscription's keys are not valid");
        }
    }

    private static boolean knownService(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && PUSH_SERVICES.stream().anyMatch(service -> host.equals(service) || host.endsWith("." + service));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
