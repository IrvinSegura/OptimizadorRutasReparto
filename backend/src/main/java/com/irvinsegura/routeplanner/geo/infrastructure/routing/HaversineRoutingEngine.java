package com.irvinsegura.routeplanner.geo.infrastructure.routing;

import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;

/**
 * Estimates from straight lines: distance times a detour factor, at an average speed. Good enough to plan without a
 * routing engine (tests, demos, a first look) and instant for any size.
 */
class HaversineRoutingEngine implements RoutingEngine {

    private final double detourFactor;
    private final double metersPerSecond;

    HaversineRoutingEngine(double speedKmh, double detourFactor) {
        this.detourFactor = detourFactor;
        this.metersPerSecond = speedKmh * 1000 / 3600;
    }

    @Override
    public String name() {
        return "haversine";
    }

    @Override
    public String profile() {
        return "straight-line";
    }

    @Override
    public String mapVersion() {
        return "none";
    }

    @Override
    public boolean cacheable() {
        return false;
    }

    @Override
    public int maxTableSide() {
        return Integer.MAX_VALUE;
    }

    @Override
    public LegTable table(List<GeoPoint> sources, List<GeoPoint> destinations) {
        long[][] seconds = new long[sources.size()][destinations.size()];
        long[][] meters = new long[sources.size()][destinations.size()];
        for (int s = 0; s < sources.size(); s++) {
            for (int d = 0; d < destinations.size(); d++) {
                double roadMeters = sources.get(s).distanceMetersTo(destinations.get(d)) * detourFactor;
                meters[s][d] = Math.round(roadMeters);
                seconds[s][d] = Math.round(roadMeters / metersPerSecond);
            }
        }
        return new LegTable(seconds, meters);
    }

    @Override
    public List<GeoPoint> route(List<GeoPoint> waypoints) {
        return List.copyOf(waypoints);
    }
}
