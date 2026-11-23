package com.irvinsegura.routeplanner.geo.domain.port;

import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;

/**
 * A road routing engine: OSRM, Valhalla, or straight-line estimates.
 */
public interface RoutingEngine {

    /** Identifies the engine in the leg cache, e.g. {@code osrm}. */
    String name();

    /** The vehicle profile, e.g. {@code car}. */
    String profile();

    /** The version of the road data: legs computed on older maps are not reused. */
    String mapVersion();

    /** Whether legs are worth caching: true for engines that answer over the network. */
    boolean cacheable();

    /** The largest number of sources (and of destinations) one {@link #table} call may take. */
    int maxTableSide();

    /**
     * Time and distance from every source to every destination.
     */
    LegTable table(List<GeoPoint> sources, List<GeoPoint> destinations);

    /**
     * The line through the waypoints in order.
     */
    List<GeoPoint> route(List<GeoPoint> waypoints);
}
