package com.irvinsegura.routeplanner.geo.application;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.domain.port.TrafficStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Learned traffic factors, applied only once someone turns them on. The organization must be bound.
 */
@Service
class TrafficProfileService implements TrafficProfiles {

    private final TrafficStore store;

    TrafficProfileService(TrafficStore store) {
        this.store = store;
    }

    @Override
    @Transactional(readOnly = true)
    public TrafficProfile active() {
        TrafficState state = store.state();
        return state.enabled() ? TrafficProfile.of(state.factors()) : TrafficProfile.NEUTRAL;
    }

    @Override
    @Transactional(readOnly = true)
    public TrafficState state() {
        return store.state();
    }

    @Override
    @Transactional
    public void replaceLearned(List<Factor> factors, Instant learnedAt) {
        store.replaceFactors(factors, learnedAt);
    }

    @Override
    @Transactional
    public void setEnabled(boolean enabled, UUID changedBy, Instant changedAt) {
        store.setEnabled(enabled, changedBy, changedAt);
    }
}
