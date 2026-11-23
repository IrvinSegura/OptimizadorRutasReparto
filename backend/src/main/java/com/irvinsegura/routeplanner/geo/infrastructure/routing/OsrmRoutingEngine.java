package com.irvinsegura.routeplanner.geo.infrastructure.routing;

import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.model.RoutingUnavailableException;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.geo.infrastructure.config.GeoProperties;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * OSRM's HTTP API: {@code /table} for matrices and {@code /route} for geometry. Coordinates go lon,lat.
 */
class OsrmRoutingEngine implements RoutingEngine {

    // A pair OSRM cannot connect (an island, a closed road network) still needs a value: far enough that the
    // optimizer avoids it, finite so the arithmetic stays sane
    private static final double UNREACHABLE_DETOUR = 5.0;

    private final RestClient http;
    private final GeoProperties.Osrm settings;

    OsrmRoutingEngine(RestClient http, GeoProperties.Osrm settings) {
        this.http = http;
        this.settings = settings;
    }

    @Override
    public String name() {
        return "osrm";
    }

    @Override
    public String profile() {
        return settings.profile();
    }

    @Override
    public String mapVersion() {
        return settings.mapVersion();
    }

    @Override
    public boolean cacheable() {
        return true;
    }

    @Override
    public int maxTableSide() {
        return settings.maxTableSide();
    }

    @Override
    public LegTable table(List<GeoPoint> sources, List<GeoPoint> destinations) {
        List<GeoPoint> coordinates = new ArrayList<>(sources);
        coordinates.addAll(destinations);
        String sourceIndexes = indexes(0, sources.size());
        String destinationIndexes = indexes(sources.size(), coordinates.size());
        TableResponse response;
        try {
            response = http.get()
                    .uri("/table/v1/driving/{coordinates}?sources={sources}&destinations={destinations}"
                                    + "&annotations=duration,distance",
                            coordinates(coordinates), sourceIndexes, destinationIndexes)
                    .retrieve()
                    .body(TableResponse.class);
        } catch (RestClientException e) {
            throw new RoutingUnavailableException(e.getMessage());
        }
        if (response == null || !"Ok".equals(response.code())) {
            throw new RoutingUnavailableException(response == null ? "empty answer" : response.message());
        }
        long[][] seconds = new long[sources.size()][destinations.size()];
        long[][] meters = new long[sources.size()][destinations.size()];
        for (int s = 0; s < sources.size(); s++) {
            for (int d = 0; d < destinations.size(); d++) {
                Double duration = response.durations().get(s).get(d);
                Double distance = response.distances().get(s).get(d);
                if (duration == null || distance == null) {
                    double straight = sources.get(s).distanceMetersTo(destinations.get(d)) * UNREACHABLE_DETOUR;
                    meters[s][d] = Math.round(straight);
                    seconds[s][d] = Math.round(straight / 5.0);
                } else {
                    seconds[s][d] = Math.round(duration);
                    meters[s][d] = Math.round(distance);
                }
            }
        }
        return new LegTable(seconds, meters);
    }

    @Override
    public List<GeoPoint> route(List<GeoPoint> waypoints) {
        RouteResponse response;
        try {
            response = http.get()
                    .uri("/route/v1/driving/{coordinates}?overview=full&geometries=geojson", coordinates(waypoints))
                    .retrieve()
                    .body(RouteResponse.class);
        } catch (RestClientException e) {
            throw new RoutingUnavailableException(e.getMessage());
        }
        if (response == null || !"Ok".equals(response.code()) || response.routes().isEmpty()) {
            throw new RoutingUnavailableException(response == null ? "empty answer" : response.message());
        }
        return response.routes().getFirst().geometry().coordinates().stream()
                .map(pair -> new GeoPoint(pair.get(1), pair.get(0)))
                .toList();
    }

    private static String coordinates(List<GeoPoint> points) {
        return points.stream()
                .map(point -> String.format(Locale.ROOT, "%.6f,%.6f", point.longitude(), point.latitude()))
                .collect(Collectors.joining(";"));
    }

    private static String indexes(int fromInclusive, int toExclusive) {
        return IntStream.range(fromInclusive, toExclusive).mapToObj(Integer::toString).collect(Collectors.joining(";"));
    }

    record TableResponse(String code, String message, List<List<Double>> durations, List<List<Double>> distances) {
    }

    record RouteResponse(String code, String message, List<Route> routes) {
    }

    record Route(Geometry geometry) {
    }

    record Geometry(List<List<Double>> coordinates) {
    }
}
