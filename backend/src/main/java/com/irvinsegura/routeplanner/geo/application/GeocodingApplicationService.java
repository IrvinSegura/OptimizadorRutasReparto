package com.irvinsegura.routeplanner.geo.application;

import com.irvinsegura.routeplanner.geo.GeocodingService;
import com.irvinsegura.routeplanner.geo.domain.port.Geocoder;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Geocodes one address at a time, spacing calls as the provider's usage policy asks (Nominatim's public service
 * allows one per second).
 */
@Service
public class GeocodingApplicationService implements GeocodingService {

    /** Below this, a person confirms the point on the map before it is used for deliveries. */
    static final double PRECISE_CONFIDENCE = 0.8;

    private final Geocoder geocoder;
    // Fair: a big import waits its turn behind the calls of other organizations instead of keeping the lock
    private final ReentrantLock lock = new ReentrantLock(true);
    private long lastCallNanos;

    GeocodingApplicationService(Geocoder geocoder) {
        this.geocoder = geocoder;
    }

    @Override
    public Optional<GeocodeResult> geocode(AddressQuery address) {
        String text = address.asText();
        if (text.isBlank()) {
            return Optional.empty();
        }
        return inTurn(() -> geocoder.geocode(text)
                .map(candidate -> new GeocodeResult(candidate.point(), candidate.confidence(),
                        candidate.formattedAddress(), candidate.confidence() >= PRECISE_CONFIDENCE)));
    }

    @Override
    public Optional<PlaceAddress> reverse(GeoPoint point) {
        return inTurn(() -> geocoder.reverse(point)
                .map(address -> new PlaceAddress(address.line(), address.neighborhood(), address.postalCode(),
                        address.city(), address.state(), address.formattedAddress())));
    }

    // One call at a time, spaced as the provider asks
    private <T> T inTurn(Supplier<T> call) {
        lock.lock();
        try {
            waitForTurn(geocoder.minimumInterval());
            return call.get();
        } finally {
            lastCallNanos = System.nanoTime();
            lock.unlock();
        }
    }

    private void waitForTurn(Duration interval) {
        long waitNanos = lastCallNanos + interval.toNanos() - System.nanoTime();
        if (lastCallNanos != 0 && waitNanos > 0) {
            try {
                Thread.sleep(Duration.ofNanos(waitNanos));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
