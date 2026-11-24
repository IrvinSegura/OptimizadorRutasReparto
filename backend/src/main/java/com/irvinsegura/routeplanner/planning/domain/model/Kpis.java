package com.irvinsegura.routeplanner.planning.domain.model;

public record Kpis(
        int vehiclesUsed,
        int vehiclesAvailable,
        int assignedOrders,
        int unassignedOrders,
        long distanceMeters,
        long driveSeconds,
        long workSeconds,
        long waitSeconds,
        int lateStops,
        long costCents,
        long co2Grams) {

    public Kpis(int vehiclesUsed, int vehiclesAvailable, int assignedOrders, int unassignedOrders,
            long distanceMeters, long driveSeconds, long workSeconds, long waitSeconds, int lateStops,
            long costCents) {
        this(vehiclesUsed, vehiclesAvailable, assignedOrders, unassignedOrders, distanceMeters, driveSeconds,
                workSeconds, waitSeconds, lateStops, costCents, 0);
    }
}
