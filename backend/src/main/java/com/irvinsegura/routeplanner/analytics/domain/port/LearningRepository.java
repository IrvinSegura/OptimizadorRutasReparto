package com.irvinsegura.routeplanner.analytics.domain.port;

import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations.Proofs;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Learned;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What is learned from the facts, and the suggestions people dismissed. The organization must be bound.
 */
public interface LearningRepository {

    /**
     * Per place, its most recent deliveries with a service time between the bounds (arrival to proof), at most
     * {@code recent} of them; places with fewer than {@code minVisits} are left out.
     */
    List<Learned> serviceTimes(int recent, int minVisits, int shortestSeconds, int longestSeconds);

    /** What was suggested when each place's service time suggestion was dismissed, by place. */
    Map<UUID, Integer> dismissedServiceTimes();

    void dismissServiceTime(UUID locationId, int suggestedSeconds, UUID dismissedBy, Instant at);

    /**
     * Per place, where its most recent deliveries recorded their proof, at most {@code recent} of them, most recent
     * first; places with fewer than {@code minProofs} are left out.
     */
    List<Proofs> proofPoints(int recent, int minProofs);

    /** The point that was suggested when each place's location suggestion was dismissed, by place. */
    Map<UUID, GeoPoint> dismissedLocations();

    void dismissLocation(UUID locationId, GeoPoint suggested, int distanceMeters, UUID dismissedBy, Instant at);

    /** The places whose demand forecast for the day someone dismissed. */
    Set<UUID> dismissedDemand(LocalDate date);

    /** Hides the place's forecast for that day; a place keeps one such dismissal, the latest. */
    void dismissDemand(UUID locationId, LocalDate date, UUID dismissedBy, Instant at);
}
