package com.irvinsegura.routeplanner.planning.domain.model;

/**
 * @param pinned a person fixed it to this vehicle: optimizing again keeps it there, maybe in another place
 */
public record PlannedStop(String visitId, long arrivesAt, long serviceStartsAt, long departsAt, long waitSeconds,
        long lateSeconds, boolean pinned) {
}
