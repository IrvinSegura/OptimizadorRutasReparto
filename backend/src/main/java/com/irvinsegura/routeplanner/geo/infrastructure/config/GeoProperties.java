package com.irvinsegura.routeplanner.geo.infrastructure.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Which routing engine and geocoder to use.
 */
@ConfigurationProperties("routeplanner.geo")
public record GeoProperties(@DefaultValue Routing routing, @DefaultValue Geocoding geocoding) {

    public enum Engine {
        /** Straight-line distance stretched by a detour factor, at a fixed speed. Needs nothing running. */
        HAVERSINE,
        /** OSRM with real roads; see routing/prepare-region.sh. */
        OSRM,
        /** Valhalla with real roads and, if its tiles carry them, live traffic speeds. */
        VALHALLA
    }

    public enum GeocoderProvider {
        /** No geocoding: every address without coordinates waits for a person to place it on the map. */
        NONE,
        /** Any Nominatim-compatible search API, ideally self-hosted. */
        NOMINATIM
    }

    public record Routing(
            @DefaultValue("haversine") Engine engine,
            @DefaultValue Haversine haversine,
            @DefaultValue Osrm osrm,
            @DefaultValue Valhalla valhalla) {
    }

    /**
     * @param speedKmh average speed in town, stops and traffic included
     * @param detourFactor how much longer roads are than a straight line; 1.3 is typical of Mexican cities
     */
    public record Haversine(@DefaultValue("28") double speedKmh, @DefaultValue("1.3") double detourFactor) {
    }

    /**
     * @param mapVersion change it after loading new road data, so cached legs are computed again
     * @param maxTableSide sources (and destinations) per table request; osrm-routed's --max-table-size must allow
     *        twice this
     */
    public record Osrm(
            @DefaultValue("http://localhost:5000") URI baseUrl,
            @DefaultValue("car") String profile,
            @DefaultValue("1") String mapVersion,
            @DefaultValue("100") int maxTableSide,
            @DefaultValue("30s") Duration timeout) {
    }

    /**
     * @param costing Valhalla's vehicle model: {@code auto}, {@code truck}, {@code motorcycle}
     * @param mapVersion change it after loading new tiles, so cached legs are computed again
     * @param maxTableSide sources (and targets) per matrix request; its square must fit Valhalla's
     *        {@code max_matrix_location_pairs}
     * @param liveTraffic ask for trips leaving now, so Valhalla weighs its live traffic tiles; legs are then not
     *        cached and the learned traffic factors should stay off, or the traffic counts twice
     */
    public record Valhalla(
            @DefaultValue("http://localhost:8002") URI baseUrl,
            @DefaultValue("auto") String costing,
            @DefaultValue("1") String mapVersion,
            @DefaultValue("50") int maxTableSide,
            @DefaultValue("false") boolean liveTraffic,
            @DefaultValue("30s") Duration timeout) {
    }

    /**
     * @param minimumInterval the public Nominatim service allows one request per second
     */
    public record Geocoding(
            @DefaultValue("none") GeocoderProvider provider,
            @DefaultValue("https://nominatim.openstreetmap.org") URI baseUrl,
            @DefaultValue("mx") String countryCodes,
            @DefaultValue("1s") Duration minimumInterval,
            @DefaultValue("10s") Duration timeout) {
    }
}
