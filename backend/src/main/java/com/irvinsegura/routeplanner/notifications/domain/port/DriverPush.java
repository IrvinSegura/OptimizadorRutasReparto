package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.PushSubscription;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Notices to the drivers' phones through the browsers' push services.
 */
public final class DriverPush {

    private DriverPush() {
    }

    /**
     * What the phone shows: a title, a line, and a tag so a newer notice about the same thing replaces the older.
     */
    public record PushMessage(String title, String body, String tag) {
    }

    public enum PushResult {
        SENT,
        /** The phone dropped the subscription: forget it. */
        GONE,
        /** It may work later; a notice is not worth retrying, the app syncs anyway. */
        FAILED
    }

    public interface PushSender {

        /**
         * The key the phone subscribes with; empty when push is turned off.
         */
        Optional<String> publicKey();

        PushResult send(PushSubscription subscription, PushMessage message);
    }

    /**
     * The organization must be bound.
     */
    public interface PushSubscriptionRepository {

        /** Saves the phone's subscription, replacing the one it had. */
        void save(PushSubscription subscription);

        void delete(UUID deviceId);

        /** The subscriptions of the driver's phones that are still active. */
        List<PushSubscription> ofDriver(UUID driverId);
    }
}
