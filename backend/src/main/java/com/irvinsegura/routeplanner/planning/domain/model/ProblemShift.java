package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ProblemShift(
        UUID vehicleId,
        String vehicleName,
        String plate,
        UUID driverId,
        String driverName,
        UUID depotId,
        LocalTime starts,
        LocalTime ends,
        int maxWorkMinutes,
        List<Long> capacity,
        Set<VehicleSkill> skills,
        long fixedCostCents,
        long costPerKmCents,
        String vehicleType,
        long co2GramsPerKm,
        UUID returnDepotId) {

    /** Snapshots taken before the type was kept have none: no zone keeps them out. */
    public ProblemShift(UUID vehicleId, String vehicleName, String plate, UUID driverId, String driverName,
            UUID depotId, LocalTime starts, LocalTime ends, int maxWorkMinutes, List<Long> capacity,
            Set<VehicleSkill> skills, long fixedCostCents, long costPerKmCents) {
        this(vehicleId, vehicleName, plate, driverId, driverName, depotId, starts, ends, maxWorkMinutes, capacity,
                skills, fixedCostCents, costPerKmCents, null, 0, null);
    }

    /** Where the vehicle ends the day; {@code returnDepotId} is null when that is where it loads. */
    public UUID endDepotId() {
        return returnDepotId == null ? depotId : returnDepotId;
    }
}
