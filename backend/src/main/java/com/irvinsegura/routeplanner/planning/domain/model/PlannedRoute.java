package com.irvinsegura.routeplanner.planning.domain.model;

import java.util.List;
import java.util.UUID;

/**
 * One vehicle's route; an unused vehicle has no stops.
 *
 * @param peakLoad the most it carries at any point, per dimension
 * @param locked a person fixed it as it is: optimizing again leaves it alone
 * @param co2Grams what its kilometers give off; 0 in plans made before emissions were kept
 */
public record PlannedRoute(
        UUID vehicleId,
        long leavesAt,
        long returnsAt,
        long distanceMeters,
        long driveSeconds,
        long workSeconds,
        long costCents,
        List<Long> peakLoad,
        List<PlannedStop> stops,
        boolean locked,
        long co2Grams) {

    public PlannedRoute {
        peakLoad = List.copyOf(peakLoad);
        stops = List.copyOf(stops);
    }

    public PlannedRoute(UUID vehicleId, long leavesAt, long returnsAt, long distanceMeters, long driveSeconds,
            long workSeconds, long costCents, List<Long> peakLoad, List<PlannedStop> stops, boolean locked) {
        this(vehicleId, leavesAt, returnsAt, distanceMeters, driveSeconds, workSeconds, costCents, peakLoad, stops,
                locked, 0);
    }
}
