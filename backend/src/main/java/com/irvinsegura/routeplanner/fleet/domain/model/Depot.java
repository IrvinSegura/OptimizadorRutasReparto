package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Where vehicles load and start their routes.
 */
public record Depot(UUID id, String name, String address, GeoPoint point, LocalTime loadingOpens,
        LocalTime loadingCloses) {

    public Depot {
        name = Fields.required(name, 80, "depot name");
        address = Fields.optional(address, 200, "depot address");
        if (point == null) {
            throw new InvalidFleetException("A depot needs its point on the map");
        }
        if (loadingOpens == null || loadingCloses == null || !loadingOpens.isBefore(loadingCloses)) {
            throw new InvalidFleetException("Loading hours must open before they close");
        }
    }
}
