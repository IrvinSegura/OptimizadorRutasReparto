package com.irvinsegura.routeplanner.fleet.domain.model;

import java.time.LocalTime;
import java.util.UUID;

/**
 * Which vehicle goes out with which driver on a day, and when.
 *
 * @param driverId null for a vehicle that has no driver yet: it is not planned
 */
public record Assignment(UUID vehicleId, UUID driverId, LocalTime starts, LocalTime ends, String notes) {

    public Assignment {
        if (vehicleId == null) {
            throw new InvalidFleetException("Each assignment names a vehicle");
        }
        if (starts == null || ends == null || !starts.isBefore(ends)) {
            throw new InvalidFleetException("A vehicle's day must start before it ends");
        }
        notes = Fields.optional(notes, 200, "notes");
    }
}
