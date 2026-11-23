package com.irvinsegura.routeplanner.geo;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.Optional;

/**
 * Turns addresses into points.
 */
public interface GeocodingService {

    /**
     * Looks the address up with the configured provider, waiting as its usage policy asks between calls. Empty when no
     * provider is configured or nothing was found.
     */
    Optional<GeocodeResult> geocode(AddressQuery address);

    /**
     * The address at a point, with the same pacing as {@link #geocode}. Empty when no provider is configured or it
     * knows no address there.
     */
    Optional<PlaceAddress> reverse(GeoPoint point);

    /**
     * @param line street and number
     * @param formattedAddress the provider's full text
     */
    record PlaceAddress(String line, String neighborhood, String postalCode, String city, String state,
            String formattedAddress) {
    }

    /**
     * An address the Mexican way: street and number, colonia, postal code, municipality and state.
     */
    record AddressQuery(String line, String neighborhood, String postalCode, String city, String state) {

        public String asText() {
            StringBuilder text = new StringBuilder();
            for (String part : new String[] {line, neighborhood, postalCode, city, state}) {
                if (part != null && !part.isBlank()) {
                    if (!text.isEmpty()) {
                        text.append(", ");
                    }
                    text.append(part.strip());
                }
            }
            return text.toString();
        }
    }

    /**
     * @param confidence from 0 to 1: how precisely the point matches the address
     * @param precise whether the point is good enough to deliver without a person checking it on the map
     */
    record GeocodeResult(GeoPoint point, double confidence, String formattedAddress, boolean precise) {
    }
}
