package com.irvinsegura.routeplanner.geo.infrastructure.routing;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.model.RoutingUnavailableException;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.geo.infrastructure.config.GeoProperties;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Valhalla's HTTP API: {@code /sources_to_targets} for matrices and {@code /route} for geometry. With live traffic on,
 * every request asks for the trip leaving now, so Valhalla weighs the speeds of its traffic tiles; those times change
 * minute to minute, so they are not cached.
 */
class ValhallaRoutingEngine implements RoutingEngine {

    // Same fallback as OSRM for a pair the roads do not connect: far, but finite
    private static final double UNREACHABLE_DETOUR = 5.0;
    // Valhalla encodes shapes as polylines with six decimals
    private static final double POLYLINE_PRECISION = 1e6;

    private final RestClient http;
    private final GeoProperties.Valhalla settings;

    ValhallaRoutingEngine(RestClient http, GeoProperties.Valhalla settings) {
        this.http = http;
        this.settings = settings;
    }

    @Override
    public String name() {
        return "valhalla";
    }

    @Override
    public String profile() {
        return settings.costing();
    }

    @Override
    public String mapVersion() {
        return settings.mapVersion();
    }

    @Override
    public boolean cacheable() {
        return !settings.liveTraffic();
    }

    @Override
    public int maxTableSide() {
        return settings.maxTableSide();
    }

    @Override
    public LegTable table(List<GeoPoint> sources, List<GeoPoint> destinations) {
        Map<String, Object> body = request();
        body.put("sources", locations(sources));
        body.put("targets", locations(destinations));
        MatrixResponse response = post("/sources_to_targets", body, MatrixResponse.class);
        if (response.sourcesToTargets() == null || response.sourcesToTargets().size() != sources.size()) {
            throw new RoutingUnavailableException("matrix without one row per source");
        }
        long[][] seconds = new long[sources.size()][destinations.size()];
        long[][] meters = new long[sources.size()][destinations.size()];
        for (int s = 0; s < sources.size(); s++) {
            List<Cell> row = response.sourcesToTargets().get(s);
            for (int d = 0; d < destinations.size(); d++) {
                Cell cell = d < row.size() ? row.get(d) : null;
                if (cell == null || cell.time() == null || cell.distance() == null) {
                    double straight = sources.get(s).distanceMetersTo(destinations.get(d)) * UNREACHABLE_DETOUR;
                    meters[s][d] = Math.round(straight);
                    seconds[s][d] = Math.round(straight / 5.0);
                } else {
                    seconds[s][d] = Math.round(cell.time());
                    meters[s][d] = Math.round(cell.distance() * 1000);
                }
            }
        }
        return new LegTable(seconds, meters);
    }

    @Override
    public List<GeoPoint> route(List<GeoPoint> waypoints) {
        Map<String, Object> body = request();
        body.put("locations", locations(waypoints));
        body.put("directions_type", "none");
        RouteResponse response = post("/route", body, RouteResponse.class);
        if (response.trip() == null || response.trip().legs() == null || response.trip().legs().isEmpty()) {
            throw new RoutingUnavailableException("route without legs");
        }
        List<GeoPoint> line = new ArrayList<>();
        for (RouteLeg leg : response.trip().legs()) {
            List<GeoPoint> shape = decode(leg.shape());
            // Each leg starts where the previous one ended
            line.addAll(line.isEmpty() ? shape : shape.subList(Math.min(1, shape.size()), shape.size()));
        }
        return line;
    }

    private Map<String, Object> request() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("costing", settings.costing());
        body.put("units", "kilometers");
        if (settings.liveTraffic()) {
            // type 0: leave now, which is what makes Valhalla read live speeds
            body.put("date_time", Map.of("type", 0));
        }
        return body;
    }

    private <T> T post(String path, Map<String, Object> body, Class<T> type) {
        T response;
        try {
            response = http.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(type);
        } catch (RestClientException e) {
            throw new RoutingUnavailableException(e.getMessage());
        }
        if (response == null) {
            throw new RoutingUnavailableException("empty answer");
        }
        return response;
    }

    private static List<Map<String, Double>> locations(List<GeoPoint> points) {
        return points.stream().map(point -> Map.of("lat", point.latitude(), "lon", point.longitude())).toList();
    }

    /** Google's encoded polyline, six decimals: latitude then longitude, each as a zigzag varint of the change. */
    static List<GeoPoint> decode(String encoded) {
        List<GeoPoint> points = new ArrayList<>();
        if (encoded == null) {
            return points;
        }
        int index = 0;
        long latitude = 0;
        long longitude = 0;
        while (index < encoded.length()) {
            long[] next = new long[2];
            for (int axis = 0; axis < 2; axis++) {
                long result = 0;
                int shift = 0;
                int chunk;
                do {
                    chunk = encoded.charAt(index++) - 63;
                    result |= (long) (chunk & 0x1f) << shift;
                    shift += 5;
                } while (chunk >= 0x20);
                next[axis] = (result & 1) != 0 ? ~(result >> 1) : result >> 1;
            }
            latitude += next[0];
            longitude += next[1];
            points.add(new GeoPoint(latitude / POLYLINE_PRECISION, longitude / POLYLINE_PRECISION));
        }
        return points;
    }

    record MatrixResponse(@JsonProperty("sources_to_targets") List<List<Cell>> sourcesToTargets) {
    }

    /** Distance in kilometers, time in seconds; both null when no road connects the pair. */
    record Cell(Double distance, Double time) {
    }

    record RouteResponse(Trip trip) {
    }

    record Trip(List<RouteLeg> legs) {
    }

    record RouteLeg(String shape) {
    }
}
