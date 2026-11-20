package com.irvinsegura.routeplanner.analytics.domain.port;

import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The legs the bound organization's trucks drove, the input of traffic learning.
 */
public interface LegObservationRepository {

    /** Puts these in place of the route's legs; an empty list forgets them. */
    void replaceRoute(UUID routeId, List<LegObservation> legs);

    /** The legs of the days, both included. */
    List<LegObservation> between(LocalDate from, LocalDate to);
}
