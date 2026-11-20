package com.irvinsegura.routeplanner.analytics.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

/**
 * The read model reports come from, and the rules that turn what happened on a route into it. Times of day are
 * seconds since local midnight of the service date.
 */
public final class Facts {

    /** Delivered, fully or partly. */
    public static final Set<String> DELIVERED = Set.of("DELIVERED", "PARTIALLY_DELIVERED");

    /** An odometer gap larger than this in one day is a typo, not a trip. */
    static final long MAX_ODOMETER_KM_PER_DAY = 2_000;

    private Facts() {
    }

    /**
     * @param actualMeters what the vehicle drove, null when unknown
     * @param actualSource ODOMETER or GPS, null when unknown
     * @param actualSeconds from leaving to finishing, null until it finished
     * @param costCents null until the route finished
     * @param utilization the plan's load over the vehicle's capacity on its fullest dimension, null when unknown
     */
    public record RouteFact(UUID routeId, LocalDate serviceDate, UUID vehicleId, String vehicleName, UUID driverId,
            String driverName, String status, int stopsTotal, long plannedMeters, Long actualMeters,
            String actualSource, long plannedSeconds, Long actualSeconds, Long costCents, String currency,
            Double utilization, Long co2Grams) {
    }

    /**
     * @param onTime delivered before its last window closed plus the tolerance; null unless delivered
     * @param inFull delivered with every order complete; null unless delivered
     * @param delaySeconds arrival minus the planned arrival, late is positive; null until it arrived
     * @param actualServiceSeconds arrival to the proof; null unless both are known
     * @param outsideGeofence null without a proof
     * @param firstEta the first estimate the stop got on the street; null without one
     * @param etaErrorSeconds arrival minus {@code firstEta}, late is positive; null unless both are known
     */
    public record StopFact(UUID stopId, UUID routeId, LocalDate serviceDate, UUID driverId, UUID locationId,
            String customerCode, String customerName, GeoPoint point, String status, Instant plannedArrival,
            Instant arrivedAt, Instant completedAt, Boolean onTime, Boolean inFull, String failureReason,
            Integer delaySeconds, int plannedServiceSeconds, Integer actualServiceSeconds, Boolean outsideGeofence,
            Instant firstEta, Integer etaErrorSeconds, GeoPoint proofPoint) {
    }

    /** An estimate this close to the real arrival, either way, counts as right: the customer waited no surprise. */
    public static final long ETA_ACCURATE_SECONDS = 15 * 60;

    /**
     * How far the real arrival was from the first estimate, late is positive. Null unless both are known.
     */
    public static Integer etaError(Instant arrival, Instant firstEta) {
        return arrival == null || firstEta == null ? null
                : Math.toIntExact(arrival.getEpochSecond() - firstEta.getEpochSecond());
    }

    /** What an organization pays to run a vehicle, in cents. */
    public record Rates(long fixedCents, long perKmCents, long perHourCents) {
    }

    public record Measured(long meters, String source) {
    }

    public static boolean delivered(String status) {
        return DELIVERED.contains(status);
    }

    /**
     * Whether an arrival is within the stop's hours: before its last window closes plus the tolerance. Arriving
     * early counts as on time, the driver waits. A stop that receives at any time is always on time.
     */
    public static boolean onTime(long arrivalSecondsOfDay, List<TimeWindow> windows, long toleranceSeconds) {
        if (windows.isEmpty()) {
            return true;
        }
        long closes = windows.stream().mapToLong(window -> window.closes().toSecondOfDay()).max().orElseThrow();
        return arrivalSecondsOfDay <= closes + toleranceSeconds;
    }

    /**
     * The odometer when the driver wrote down a plausible pair of readings, else the GPS path, else nothing.
     */
    public static Measured driven(Integer odometerStartKm, Integer odometerEndKm, OptionalLong gpsMeters) {
        if (odometerStartKm != null && odometerEndKm != null && odometerEndKm >= odometerStartKm
                && odometerEndKm - odometerStartKm <= MAX_ODOMETER_KM_PER_DAY) {
            return new Measured((odometerEndKm - odometerStartKm) * 1_000L, "ODOMETER");
        }
        return gpsMeters.isPresent() ? new Measured(gpsMeters.getAsLong(), "GPS") : null;
    }

    /** Fixed cost plus kilometers and hours at the organization's rates. */
    public static long cost(long meters, long seconds, Rates rates) {
        return rates.fixedCents() + Math.round(meters / 1_000.0 * rates.perKmCents())
                + Math.round(seconds / 3_600.0 * rates.perHourCents());
    }

    /**
     * How full the plan loaded the vehicle on its fullest dimension: 0.8 is 80 %. Dimensions the vehicle has no
     * capacity in are left out; null when none is left.
     *
     * @param loads what each stop takes, aligned with {@code capacity}
     */
    public static Double utilization(List<List<Long>> loads, List<Long> capacity) {
        Double fullest = null;
        for (int d = 0; d < capacity.size(); d++) {
            long holds = capacity.get(d);
            if (holds <= 0) {
                continue;
            }
            long loaded = 0;
            for (List<Long> load : loads) {
                loaded += d < load.size() ? load.get(d) : 0;
            }
            double share = (double) loaded / holds;
            fullest = fullest == null ? share : Math.max(fullest, share);
        }
        return fullest;
    }
}
