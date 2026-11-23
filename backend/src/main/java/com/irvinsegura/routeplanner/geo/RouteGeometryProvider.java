package com.irvinsegura.routeplanner.geo;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;

/**
 * The shape of a route on the map.
 */
public interface RouteGeometryProvider {

    /**
     * The line a vehicle follows through the waypoints in order: along the streets with a routing engine, straight
     * segments without one.
     */
    List<GeoPoint> geometry(List<GeoPoint> waypoints);
}
