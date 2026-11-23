package com.irvinsegura.routeplanner.geo.domain.port;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Duration;
import java.util.Optional;

/**
 * A geocoding provider.
 */
public interface Geocoder {

    Optional<Candidate> geocode(String address);

    /** The address at a point, or empty when the provider knows none there. */
    Optional<Address> reverse(GeoPoint point);

    /** The shortest time between two calls the provider's usage policy allows. */
    Duration minimumInterval();

    /**
     * @param confidence from 0 to 1
     */
    record Candidate(GeoPoint point, double confidence, String formattedAddress) {
    }

    /**
     * @param line street and number, as people write it
     * @param formattedAddress the provider's full text
     */
    record Address(String line, String neighborhood, String postalCode, String city, String state,
            String formattedAddress) {
    }
}
