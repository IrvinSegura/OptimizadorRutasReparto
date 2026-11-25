package com.irvinsegura.routeplanner.tracking;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The estimate for a stop moved far from the first one the customer heard. Published in a transaction, once per stop
 * (a restart may announce one again; listeners keep their own record of what they sent).
 *
 * @param promisedEta the first estimate of the day, the one the route's start notice gave
 * @param eta the estimate now
 */
public record EtaShifted(UUID organizationId, LocalDate serviceDate, UUID routeId, UUID stopId, Instant promisedEta,
        Instant eta) {
}
