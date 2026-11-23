package com.irvinsegura.routeplanner.geo;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;

/**
 * Travel times and distances by road between places.
 */
public interface TravelMatrixProvider {

    /**
     * The full matrix between the points, in their order. Legs already known for the same places come from a cache,
     * so a day with yesterday's customers barely touches the routing engine.
     *
     * @throws com.irvinsegura.routeplanner.shared.domain.UnavailableException if the routing engine cannot be reached
     */
    TravelMatrix matrix(List<GeoPoint> points);

    /**
     * Driving seconds of each consecutive leg along a path whose first point is passing (a truck's position, never
     * seen again): legs from it are not cached, the legs between the other places are.
     *
     * @throws com.irvinsegura.routeplanner.shared.domain.UnavailableException if the routing engine cannot be reached
     */
    long[] legSecondsFrom(List<GeoPoint> path);
}
