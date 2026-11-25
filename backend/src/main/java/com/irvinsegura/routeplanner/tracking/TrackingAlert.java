package com.irvinsegura.routeplanner.tracking;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Something on the street a dispatcher should look at. Published in a transaction, once per stop for a delay and
 * once per leg for a detour (a restart may announce one again; listeners keep their own record of what they saw).
 */
public sealed interface TrackingAlert {

    UUID organizationId();

    LocalDate serviceDate();

    UUID routeId();

    /**
     * The estimate for a stop misses every receiving window the customer has.
     */
    record StopRunningLate(UUID organizationId, LocalDate serviceDate, UUID routeId, UUID stopId, Instant eta)
            implements TrackingAlert {
    }

    /**
     * The truck has been far from the planned path for several positions in a row.
     *
     * @param nextStopId the stop it was heading to, null once every stop is visited
     */
    record VehicleOffRoute(UUID organizationId, LocalDate serviceDate, UUID routeId, UUID nextStopId,
            int distanceMeters) implements TrackingAlert {
    }
}
