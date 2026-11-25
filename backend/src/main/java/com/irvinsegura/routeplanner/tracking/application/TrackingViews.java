package com.irvinsegura.routeplanner.tracking.application;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the tracking module shows to dispatchers and drivers, and what it announces live.
 */
public final class TrackingViews {

    private TrackingViews() {
    }

    /**
     * A route of the day and where its vehicle was last seen; the position fields are null until the phone sends one.
     *
     * @param routeStatus ASSIGNED, STARTED or COMPLETED
     */
    public record VehiclePosition(UUID routeId, LocalDate serviceDate, UUID vehicleId, String vehicleName,
            String driverName, String routeStatus, Instant recordedAt, Double latitude, Double longitude,
            Double accuracyMeters, Double speedMps, Double heading, Integer batteryPercent) {
    }

    /**
     * @param eta null once the stop is closed
     * @param late the estimate misses every window of the stop
     * @param source PLAN (the published plan, or no position yet) or GPS
     */
    public record StopEtaView(UUID stopId, int sequence, String customerName, String status, Instant plannedArrival,
            Instant eta, boolean late, String source) {
    }

    /**
     * @param plannedLine along the streets through every stop in their current order
     * @param actualLine the path the phone reported, simplified
     */
    public record RouteTracking(UUID routeId, VehiclePosition position, List<StopEtaView> stops,
            List<GeoPoint> plannedLine, List<GeoPoint> actualLine) {

        public RouteTracking {
            stops = List.copyOf(stops);
            plannedLine = List.copyOf(plannedLine);
            actualLine = List.copyOf(actualLine);
        }
    }

    /**
     * @param accepted points kept from the batch; the rest were imprecise, impossible or already known
     * @param suggestedArrival set when the vehicle stands at a pending stop
     */
    public record IngestResult(int accepted, ArrivalSuggestion suggestedArrival) {
    }

    public record ArrivalSuggestion(UUID stopId, String customerName, int distanceMeters) {
    }

    /**
     * Something a dispatcher watching the day should see now. Sent to the browsers of the organization, never stored.
     *
     * @param type position, route or eta
     */
    public record LiveUpdate(UUID organizationId, LocalDate serviceDate, String type, Object data) {

        public static LiveUpdate position(UUID organizationId, VehiclePosition position) {
            return new LiveUpdate(organizationId, position.serviceDate(), "position", position);
        }

        public static LiveUpdate route(UUID organizationId, LocalDate serviceDate, RouteChange change) {
            return new LiveUpdate(organizationId, serviceDate, "route", change);
        }

        public static LiveUpdate eta(UUID organizationId, LocalDate serviceDate, UUID routeId) {
            return new LiveUpdate(organizationId, serviceDate, "eta", new EtaChange(routeId));
        }
    }

    /**
     * @param change the name of the dispatch event, e.g. StopCompleted
     * @param stopId null for changes of the whole route
     */
    public record RouteChange(UUID routeId, String change, UUID stopId) {
    }

    public record EtaChange(UUID routeId) {
    }
}
