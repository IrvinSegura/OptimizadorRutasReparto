package com.irvinsegura.routeplanner.geo.domain.port;

import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import com.irvinsegura.routeplanner.geo.TrafficProfiles.TrafficState;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The bound organization's learned traffic factors and whether they apply.
 */
public interface TrafficStore {

    /** Off and empty when nothing was ever stored. */
    TrafficState state();

    void replaceFactors(List<Factor> factors, Instant learnedAt);

    void setEnabled(boolean enabled, UUID changedBy, Instant changedAt);
}
