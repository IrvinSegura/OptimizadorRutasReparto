package com.irvinsegura.routeplanner.analytics.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the facts of a period add up to, as the read model groups them. Counts of stops leave out those still pending:
 * visited is delivered plus failed.
 */
public final class Totals {

    private Totals() {
    }

    /**
     * @param onTime delivered stops that arrived within their hours
     * @param otif on time and with every order complete
     * @param averageDelaySeconds arrival minus plan over delivered stops, late is positive; null without any
     * @param deliveredOnCostedRoutes delivered stops on finished routes, the ones a cost is known for
     * @param etaMeasured stops whose arrival can be compared with their first estimate
     * @param etaAccurate of those, the ones that arrived within {@link Facts#ETA_ACCURATE_SECONDS} of it
     * @param averageEtaErrorSeconds how far from it they arrived, either way; null without any
     * @param averageEtaBiasSeconds arrival minus estimate, late is positive; null without any
     */
    public record StopTotals(long stops, long visited, long delivered, long failed, long onTime, long otif,
            Double averageDelaySeconds, long deliveredOnCostedRoutes, long etaMeasured, long etaAccurate,
            Double averageEtaErrorSeconds, Double averageEtaBiasSeconds) {

        public static final StopTotals NONE = new StopTotals(0, 0, 0, 0, 0, 0, null, 0, 0, 0, null, null);
    }

    /**
     * @param plannedMetersMeasured planned meters of the routes whose driven meters are known, to compare like with
     *        like
     * @param costCents of finished routes
     * @param averageUtilization over the routes it is known for; null without any
     */
    /**
     * @param co2Grams over the finished routes whose vehicle's emissions are known, which {@code co2Routes} counts
     */
    public record RouteTotals(long routes, long completed, long vehicles, long plannedMeters,
            long plannedMetersMeasured, long actualMeters, long measuredRoutes, long costCents,
            Double averageUtilization, long co2Grams, long co2Routes) {
    }

    public record DayTotals(LocalDate date, long routes, StopTotals stops) {
    }

    /**
     * A delivery zone to break results down by: a stop belongs to the first zone, in this order, whose polygon
     * covers it.
     */
    public record ZoneArea(UUID id, List<GeoPoint> area) {

        public ZoneArea {
            area = List.copyOf(area);
        }
    }

    /**
     * @param zoneId null for the stops outside every zone
     */
    public record ZoneTotals(UUID zoneId, long routes, StopTotals stops) {
    }

    public record ReasonCount(String reason, long count) {
    }

    public record DriverTotals(UUID driverId, String driverName, RouteTotals routes, StopTotals stops) {
    }

    /**
     * @param late delivered after their hours
     * @param topFailureReason the most common reason it failed; null if it never did
     * @param averageServiceSeconds arrival to proof, over the visits both are known for; null without any
     */
    public record CustomerTotals(UUID locationId, String customerCode, String customerName, long visited,
            long delivered, long failed, long late, Double averageDelaySeconds, Double averageServiceSeconds,
            int plannedServiceSeconds, String topFailureReason, LocalDate lastVisit) {
    }

    /** Customers' stars, 1 to 5. */
    public record Rating(double average, long count) {
    }

    /** About 100 m square around its center. */
    public record HeatCell(double latitude, double longitude, long count) {
    }

    public enum HeatKind {
        DELIVERIES,
        FAILURES,
        LATE
    }

    /** One stop, for the workbook. */
    public record StopRow(LocalDate serviceDate, String driverName, String vehicleName, String customerCode,
            String customerName, String status, Instant plannedArrival, Instant arrivedAt, Instant completedAt,
            Boolean onTime, Boolean inFull, Integer delaySeconds, String failureReason, Integer actualServiceSeconds,
            Instant firstEta, Integer etaErrorSeconds) {
    }
}
