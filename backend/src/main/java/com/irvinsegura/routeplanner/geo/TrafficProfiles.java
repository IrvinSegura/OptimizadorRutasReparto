package com.irvinsegura.routeplanner.geo;

import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The bound organization's traffic factors: analytics learns them, an administrator turns them on, and whoever turns
 * travel times into hours (plans, mid-day changes, arrival estimates) applies {@link #active()}.
 */
public interface TrafficProfiles {

    /** What travel times apply now: the learned factors while they are on, else {@link TrafficProfile#NEUTRAL}. */
    TrafficProfile active();

    /** Everything learned, on or off. */
    TrafficState state();

    /** Puts what was learned in place of what was there; whether they apply does not change. */
    void replaceLearned(List<Factor> factors, Instant learnedAt);

    void setEnabled(boolean enabled, UUID changedBy, Instant changedAt);

    /**
     * @param learnedAt null if nothing was learned yet
     * @param changedAt when they were last turned on or off; null if never
     * @param factors one per kind of day and band that had any data
     */
    record TrafficState(boolean enabled, Instant learnedAt, Instant changedAt, List<Factor> factors) {

        public TrafficState {
            factors = List.copyOf(factors);
        }
    }
}
