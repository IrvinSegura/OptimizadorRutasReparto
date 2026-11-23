package com.irvinsegura.routeplanner.geo.infrastructure.geocoding;

import com.irvinsegura.routeplanner.geo.domain.port.Geocoder;
import com.irvinsegura.routeplanner.geo.infrastructure.config.GeoProperties;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class Geocoders {

    private Geocoders() {
    }

    public static Geocoder create(GeoProperties.Geocoding geocoding) {
        return switch (geocoding.provider()) {
            case NONE -> new Geocoder() {
                @Override
                public Optional<Candidate> geocode(String address) {
                    return Optional.empty();
                }

                @Override
                public Optional<Address> reverse(GeoPoint point) {
                    return Optional.empty();
                }

                @Override
                public Duration minimumInterval() {
                    return Duration.ZERO;
                }
            };
            case NOMINATIM -> {
                JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                        .connectTimeout(geocoding.timeout())
                        .build());
                requests.setReadTimeout(geocoding.timeout());
                RestClient http = RestClient.builder()
                        .baseUrl(geocoding.baseUrl().toString())
                        .requestFactory(requests)
                        // Nominatim's usage policy asks every application to identify itself
                        .defaultHeader(HttpHeaders.USER_AGENT, "route-planner")
                        .build();
                yield new NominatimGeocoder(http, geocoding.countryCodes(), geocoding.minimumInterval());
            }
        };
    }
}
