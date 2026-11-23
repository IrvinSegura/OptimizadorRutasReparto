package com.irvinsegura.routeplanner.geo.infrastructure.routing;

import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.geo.infrastructure.config.GeoProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class RoutingEngines {

    private RoutingEngines() {
    }

    public static RoutingEngine create(GeoProperties.Routing routing) {
        return switch (routing.engine()) {
            case HAVERSINE -> new HaversineRoutingEngine(routing.haversine().speedKmh(),
                    routing.haversine().detourFactor());
            case OSRM -> new OsrmRoutingEngine(http(routing.osrm().baseUrl(), routing.osrm().timeout()), routing.osrm());
            case VALHALLA -> new ValhallaRoutingEngine(
                    http(routing.valhalla().baseUrl(), routing.valhalla().timeout()), routing.valhalla());
        };
    }

    private static RestClient http(URI baseUrl, Duration timeout) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build());
        requests.setReadTimeout(timeout);
        return RestClient.builder()
                .baseUrl(baseUrl.toString())
                .requestFactory(requests)
                .build();
    }
}
