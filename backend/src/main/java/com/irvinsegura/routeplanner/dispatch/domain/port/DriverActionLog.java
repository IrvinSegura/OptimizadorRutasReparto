package com.irvinsegura.routeplanner.dispatch.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Every action a driver's phone sent, kept once per phone-generated id: the base of idempotent sync.
 */
public interface DriverActionLog {

    enum Result {
        APPLIED,
        REJECTED
    }

    /**
     * @param payload the action as JSON, kept as evidence
     */
    record LoggedAction(UUID clientActionId, UUID driverId, UUID deviceId, UUID routeId, UUID stopId, String kind,
            String payload, Instant deviceTime, Instant receivedAt, Result result, String reason) {
    }

    record Outcome(Result result, String reason) {
    }

    /**
     * Records the action unless one with the same client id exists.
     *
     * @return false if it existed: the action must not be applied again
     */
    boolean insertIfAbsent(LoggedAction action);

    Optional<Outcome> find(UUID clientActionId);

    Map<UUID, Outcome> find(Collection<UUID> clientActionIds);
}
