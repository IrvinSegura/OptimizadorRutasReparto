package com.irvinsegura.routeplanner.notifications.infrastructure.push;

import com.irvinsegura.routeplanner.notifications.domain.model.PushSubscription;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushResult;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSender;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * No VAPID keys: the app does not offer notices, and anything that would be sent goes to the log.
 */
public class DisabledPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(DisabledPushSender.class);

    @Override
    public Optional<String> publicKey() {
        return Optional.empty();
    }

    @Override
    public PushResult send(PushSubscription subscription, PushMessage message) {
        log.info("Push (not sent) to device {}: {}", subscription.deviceId(), message.title());
        return PushResult.SENT;
    }
}
