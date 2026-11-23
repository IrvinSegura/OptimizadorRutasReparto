package com.irvinsegura.routeplanner.geo.infrastructure.geocoding;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.irvinsegura.routeplanner.geo.domain.port.Geocoder;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Nominatim's search API (OpenStreetMap). Confidence comes from how specific the match is: a house number is precise,
 * a street is close, a colonia or a city is only a hint.
 */
class NominatimGeocoder implements Geocoder {

    private static final Logger log = LoggerFactory.getLogger(NominatimGeocoder.class);

    private final RestClient http;
    private final String countryCodes;
    private final Duration minimumInterval;

    NominatimGeocoder(RestClient http, String countryCodes, Duration minimumInterval) {
        this.http = http;
        this.countryCodes = countryCodes;
        this.minimumInterval = minimumInterval;
    }

    @Override
    public Optional<Candidate> geocode(String address) {
        List<Place> places;
        try {
            places = http.get()
                    .uri("/search?format=jsonv2&limit=1&countrycodes={countries}&q={query}", countryCodes, address)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Place>>() {
                    });
        } catch (RestClientException e) {
            // A failed lookup leaves the address for a person to place, it does not fail the import
            log.warn("Geocoding failed: {}", e.getMessage());
            return Optional.empty();
        }
        if (places == null || places.isEmpty()) {
            return Optional.empty();
        }
        Place place = places.getFirst();
        return Optional.of(new Candidate(new GeoPoint(Double.parseDouble(place.lat()), Double.parseDouble(place.lon())),
                confidence(place.placeRank()), place.displayName()));
    }

    @Override
    public Optional<Address> reverse(GeoPoint point) {
        ReversePlace place;
        try {
            // zoom 18 asks for the building; the answer falls back to the street when there is none
            place = http.get()
                    .uri("/reverse?format=jsonv2&zoom=18&addressdetails=1&lat={lat}&lon={lon}",
                            String.format(Locale.ROOT, "%.6f", point.latitude()),
                            String.format(Locale.ROOT, "%.6f", point.longitude()))
                    .retrieve()
                    .body(ReversePlace.class);
        } catch (RestClientException e) {
            log.warn("Reverse geocoding failed: {}", e.getMessage());
            return Optional.empty();
        }
        if (place == null || place.address() == null || place.displayName() == null) {
            return Optional.empty();
        }
        return Optional.of(address(place.address(), place.displayName()));
    }

    // Nominatim names the same thing differently from place to place; the first one present wins
    static Address address(Parts parts, String displayName) {
        String street = first(parts.road(), parts.pedestrian(), parts.footway());
        String line = street == null ? null
                : parts.houseNumber() == null ? street : street + " " + parts.houseNumber();
        return new Address(line, first(parts.neighbourhood(), parts.suburb(), parts.quarter(), parts.residential(),
                        parts.cityDistrict()), parts.postcode(),
                first(parts.city(), parts.town(), parts.village(), parts.municipality()), parts.state(),
                displayName);
    }

    private static String first(String... values) {
        return Stream.of(values).filter(Objects::nonNull).findFirst().orElse(null);
    }

    @Override
    public Duration minimumInterval() {
        return minimumInterval;
    }

    // Nominatim's place_rank: 30 is a building or house number, 26-27 a street, 20-25 a neighborhood, less a town
    static double confidence(int placeRank) {
        if (placeRank >= 30) {
            return 0.95;
        }
        if (placeRank >= 26) {
            return 0.7;
        }
        if (placeRank >= 20) {
            return 0.4;
        }
        return 0.2;
    }

    record Place(String lat, String lon, @JsonProperty("display_name") String displayName,
            @JsonProperty("place_rank") int placeRank) {
    }

    record ReversePlace(@JsonProperty("display_name") String displayName, Parts address) {
    }

    // In Mexico a colonia comes as any of neighbourhood, suburb, quarter, residential or city_district
    record Parts(@JsonProperty("house_number") String houseNumber, String road, String pedestrian, String footway,
            String neighbourhood, String suburb, String quarter, String residential,
            @JsonProperty("city_district") String cityDistrict, String city, String town, String village,
            String municipality, String state, String postcode) {
    }
}
