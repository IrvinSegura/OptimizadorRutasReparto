package com.irvinsegura.routeplanner.organizations;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

/**
 * How an organization operates, as the catalog and planning modules need it.
 *
 * @param capacityDimensions the dimensions vehicles and orders are measured in, in order: every capacity and demand
 *        array is aligned with this list (WEIGHT, VOLUME, BOXES, PALLETS or UNITS)
 * @param capacityUnits the base unit of each dimension, in the same order: g, cm3 or pcs
 * @param locale the language and region documents for people are written in, e.g. es-MX
 * @param costPerKmCents money in cents of {@code currency}
 * @param requirePhoto a delivery needs at least one photo
 * @param requireSignature a delivery needs the signature of whoever receives
 * @param cashOnDelivery drivers collect payment when they deliver
 * @param locationRetentionDays how long drivers' GPS points are kept
 */
public record OperatingSettings(
        ZoneId timeZone,
        String currency,
        Locale locale,
        List<String> capacityDimensions,
        List<String> capacityUnits,
        long costPerKmCents,
        long costPerHourCents,
        long vehicleFixedCostCents,
        int windowToleranceMinutes,
        int geofenceRadiusMeters,
        boolean requirePhoto,
        boolean requireSignature,
        boolean cashOnDelivery,
        int locationRetentionDays) {

    public OperatingSettings {
        capacityDimensions = List.copyOf(capacityDimensions);
        capacityUnits = List.copyOf(capacityUnits);
    }

    public int dimensionCount() {
        return capacityDimensions.size();
    }
}
