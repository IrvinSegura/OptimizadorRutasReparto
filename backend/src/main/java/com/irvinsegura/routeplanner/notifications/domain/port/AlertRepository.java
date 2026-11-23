package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Alerts of the bound organization.
 */
public interface AlertRepository {

    /**
     * @return false when an alert with the same dedupe key exists, which is then left as it was
     */
    boolean raiseIfAbsent(DispatchAlert alert);

    /**
     * Newest first.
     */
    List<DispatchAlert> onDay(LocalDate date);

    /** Those that exist, by dedupe key. */
    Map<String, DispatchAlert> byKeys(Collection<String> dedupeKeys);

    /**
     * @return false if there is no such alert; acknowledging twice keeps the first
     */
    boolean acknowledge(UUID alertId, UUID userId, Instant now);

    /** Marks as seen the alert raised for that reason, if there is one. */
    void acknowledgeByKey(String dedupeKey, UUID userId, Instant now);

    /**
     * Closes the delays and detours about a stop that no longer needs a visit.
     *
     * @return how many were still open
     */
    int resolveForStop(UUID stopId, Instant now);

    /**
     * Closes the delays and detours of a route that ended.
     *
     * @return how many were still open
     */
    int resolveForRoute(UUID routeId, Instant now);

    /** Closes those alerts; ones already closed keep when they closed. */
    void resolve(Collection<UUID> alertIds, Instant now);
}
