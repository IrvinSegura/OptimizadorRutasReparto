package com.irvinsegura.routeplanner.tracking;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * What other modules may read about where a route's truck is and when it reaches its stops. The organization must be
 * bound.
 */
public interface TrackingQueries {

    /**
     * The current arrival estimate of every stop the route still has to visit, by stop id. Empty until the route is
     * estimated; closed stops are left out.
     */
    Map<UUID, Instant> etas(UUID routeId);

    /**
     * The first arrival estimate each of these stops got once its route started (or once it was added to a started
     * route), by stop id: what the customer was told. Stops never estimated on the street are left out, and so are
     * estimates past the GPS retention.
     */
    Map<UUID, Instant> firstEtas(Collection<UUID> stopIds);

    /**
     * Where the route's truck was last seen, if its phone ever sent a position.
     */
    Optional<VehicleFix> lastPosition(UUID routeId);

    /**
     * How far the truck drove by its GPS, along its points smoothed to about 5 m so a truck standing still does not
     * add up jitter. Empty with fewer than two points, or once the points are past their retention.
     */
    OptionalLong drivenMeters(UUID routeId);

    /**
     * @param heading degrees from north, null when the phone did not say
     */
    record VehicleFix(GeoPoint point, Instant recordedAt, Double heading) {
    }
}
