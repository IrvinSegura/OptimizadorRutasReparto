package com.irvinsegura.routeplanner.tracking.application;

import com.irvinsegura.routeplanner.tracking.TrackingQueries;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository.StoredEta;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Positions and estimates as other modules read them.
 */
@Service
class TrackingQueryService implements TrackingQueries {

    private final TrackingRepository tracking;

    TrackingQueryService(TrackingRepository tracking) {
        this.tracking = tracking;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Instant> etas(UUID routeId) {
        Map<UUID, Instant> etas = new LinkedHashMap<>();
        for (StoredEta eta : tracking.etas(routeId)) {
            etas.put(eta.stopId(), eta.eta());
        }
        return etas;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Instant> firstEtas(Collection<UUID> stopIds) {
        Map<UUID, Instant> etas = new LinkedHashMap<>();
        for (StoredEta eta : tracking.firstEtas(stopIds)) {
            etas.put(eta.stopId(), eta.eta());
        }
        return etas;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<VehicleFix> lastPosition(UUID routeId) {
        return tracking.lastPosition(routeId)
                .map(last -> new VehicleFix(last.ping().point(), last.ping().recordedAt(), last.ping().heading()));
    }

    @Override
    @Transactional(readOnly = true)
    public OptionalLong drivenMeters(UUID routeId) {
        Long meters = tracking.drivenMeters(routeId);
        return meters == null ? OptionalLong.empty() : OptionalLong.of(meters);
    }
}
