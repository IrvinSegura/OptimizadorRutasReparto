package com.irvinsegura.routeplanner.geo.infrastructure.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.model.RoutingUnavailableException;
import com.irvinsegura.routeplanner.geo.infrastructure.config.GeoProperties;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ValhallaRoutingEngineTest {

    private static final GeoPoint DEPOT = new GeoPoint(25.6866, -100.3161);
    private static final GeoPoint STORE = new GeoPoint(25.7000, -100.3000);

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://valhalla");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private ValhallaRoutingEngine engine(boolean liveTraffic) {
        return new ValhallaRoutingEngine(builder.build(), new GeoProperties.Valhalla(URI.create("http://valhalla"),
                "truck", "3", 50, liveTraffic, Duration.ofSeconds(5)));
    }

    @Test
    void readsTheMatrixInSecondsAndMeters() {
        server.expect(requestTo("http://valhalla/sources_to_targets"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.costing").value("truck"))
                .andExpect(jsonPath("$.sources[0].lat").value(25.6866))
                .andExpect(jsonPath("$.targets[1].lon").value(-100.3))
                .andExpect(jsonPath("$.date_time").doesNotExist())
                .andRespond(withSuccess("""
                        {"sources_to_targets": [[{"distance": 0, "time": 0}, {"distance": 2.75, "time": 412}]]}
                        """, MediaType.APPLICATION_JSON));

        LegTable table = engine(false).table(List.of(DEPOT), List.of(DEPOT, STORE));

        assertThat(table.seconds()[0]).containsExactly(0, 412);
        assertThat(table.meters()[0]).containsExactly(0, 2750);
        server.verify();
    }

    @Test
    void aPairNoRoadConnectsStillGetsAFarFiniteTrip() {
        server.expect(requestTo("http://valhalla/sources_to_targets"))
                .andRespond(withSuccess("""
                        {"sources_to_targets": [[{"distance": null, "time": null}]]}
                        """, MediaType.APPLICATION_JSON));

        LegTable table = engine(false).table(List.of(DEPOT), List.of(STORE));

        assertThat(table.meters()[0][0]).isGreaterThan(Math.round(DEPOT.distanceMetersTo(STORE) * 4));
        assertThat(table.seconds()[0][0]).isPositive();
    }

    @Test
    void liveTrafficAsksForTripsLeavingNowAndIsNotCached() {
        server.expect(requestTo("http://valhalla/sources_to_targets"))
                .andExpect(jsonPath("$.date_time.type").value(0))
                .andRespond(withSuccess("""
                        {"sources_to_targets": [[{"distance": 2.75, "time": 530}]]}
                        """, MediaType.APPLICATION_JSON));

        ValhallaRoutingEngine live = engine(true);

        assertThat(live.table(List.of(DEPOT), List.of(STORE)).seconds()[0][0]).isEqualTo(530);
        assertThat(live.cacheable()).isFalse();
        assertThat(engine(false).cacheable()).isTrue();
    }

    @Test
    void joinsTheLegShapesWithoutRepeatingTheirSharedPoint() {
        // Two legs: A → B and B → C, each encoded with six decimals
        String first = encode(List.of(new GeoPoint(3.85, -12.02), new GeoPoint(4.07, -12.095)));
        String second = encode(List.of(new GeoPoint(4.07, -12.095), new GeoPoint(4.3252, -12.6453)));
        server.expect(requestTo("http://valhalla/route"))
                .andExpect(jsonPath("$.locations", Matchers.hasSize(3)))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess("{\"trip\": {\"legs\": [{\"shape\": \"" + escape(first) + "\"}, {\"shape\": \""
                        + escape(second) + "\"}]}}", MediaType.APPLICATION_JSON));

        List<GeoPoint> line = engine(false).route(List.of(DEPOT, STORE, DEPOT));

        assertThat(line).hasSize(3);
        assertThat(line.get(2).latitude()).isCloseTo(4.3252, within(1e-6));
        assertThat(line.get(2).longitude()).isCloseTo(-12.6453, within(1e-6));
    }

    @Test
    void decodesGooglesReferencePolylineAtSixDecimals() {
        // The documented five-decimal example read with six decimals: the same digits, one place further right
        List<GeoPoint> points = ValhallaRoutingEngine.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@");

        assertThat(points).hasSize(3);
        assertThat(points.get(0).latitude()).isCloseTo(3.85, within(1e-6));
        assertThat(points.get(0).longitude()).isCloseTo(-12.02, within(1e-6));
        assertThat(points.get(2).latitude()).isCloseTo(4.3252, within(1e-6));
        assertThat(points.get(2).longitude()).isCloseTo(-12.6453, within(1e-6));
    }

    @Test
    void anUnreachableServerSaysRoutingIsUnavailable() {
        server.expect(requestTo("http://valhalla/route")).andRespond(withServerError());

        assertThatThrownBy(() -> engine(false).route(List.of(DEPOT, STORE)))
                .isInstanceOf(RoutingUnavailableException.class);
    }

    private static String encode(List<GeoPoint> points) {
        StringBuilder out = new StringBuilder();
        long lastLatitude = 0;
        long lastLongitude = 0;
        for (GeoPoint point : points) {
            long latitude = Math.round(point.latitude() * 1e6);
            long longitude = Math.round(point.longitude() * 1e6);
            write(out, latitude - lastLatitude);
            write(out, longitude - lastLongitude);
            lastLatitude = latitude;
            lastLongitude = longitude;
        }
        return out.toString();
    }

    private static void write(StringBuilder out, long delta) {
        long value = delta < 0 ? ~(delta << 1) : delta << 1;
        while (value >= 0x20) {
            out.append((char) ((0x20 | (value & 0x1f)) + 63));
            value >>= 5;
        }
        out.append((char) (value + 63));
    }

    private static String escape(String polyline) {
        return polyline.replace("\\", "\\\\");
    }
}
