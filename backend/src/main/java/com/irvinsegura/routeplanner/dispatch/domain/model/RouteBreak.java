package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.UUID;

/**
 * A pause the driver takes on a started route: open while {@code endedAt} is null.
 */
public record RouteBreak(UUID id, UUID routeId, Instant startedAt, Instant endedAt, GeoPoint point) {

    public boolean open() {
        return endedAt == null;
    }
}
