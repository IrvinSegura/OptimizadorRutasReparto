package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One vehicle's day.
 *
 * @param cashCountedCents what the driver handed in at the cash count; null until counted
 */
public record Route(
        UUID id,
        UUID scenarioId,
        LocalDate serviceDate,
        UUID vehicleId,
        String vehicleName,
        String plate,
        UUID driverId,
        String driverName,
        UUID depotId,
        String depotName,
        GeoPoint depot,
        UUID returnDepotId,
        String returnDepotName,
        GeoPoint returnDepot,
        RouteStatus status,
        Instant plannedStart,
        Instant plannedEnd,
        long plannedDistanceMeters,
        Instant startedAt,
        Instant completedAt,
        Integer odometerStartKm,
        Integer odometerEndKm,
        Long cashCountedCents,
        Instant cashClosedAt,
        String cashNotes,
        String currency,
        int version) {

    public static final int MAX_ODOMETER_KM = 10_000_000;

    /** Where it ends the day: its own depot unless the plan sent it to another. */
    public GeoPoint endDepot() {
        return returnDepot == null ? depot : returnDepot;
    }

    public String endDepotName() {
        return returnDepot == null ? depotName : returnDepotName;
    }

    /**
     * Starting again changes nothing; a finished route cannot start.
     */
    public Route started(Instant at, Integer odometerKm) {
        if (status == RouteStatus.STARTED) {
            return this;
        }
        requireStatus(RouteStatus.ASSIGNED, "started");
        checkOdometer(odometerKm);
        return new Route(id, scenarioId, serviceDate, vehicleId, vehicleName, plate, driverId, driverName, depotId,
                depotName, depot, returnDepotId, returnDepotName, returnDepot, RouteStatus.STARTED, plannedStart, plannedEnd, plannedDistanceMeters, at,
                completedAt, odometerKm, odometerEndKm, cashCountedCents, cashClosedAt, cashNotes, currency,
                version);
    }

    /**
     * @param stops the route's stops: none may still be waiting for a visit
     */
    public Route completed(Instant at, Integer odometerKm, List<Stop> stops) {
        requireStatus(RouteStatus.STARTED, "completed");
        checkOdometer(odometerKm);
        if (odometerKm != null && odometerStartKm != null && odometerKm < odometerStartKm) {
            throw new InvalidDispatchException("The final odometer is below the one the route started with");
        }
        long open = stops.stream().filter(stop -> stop.status().isOpen()).count();
        if (open > 0) {
            throw new DispatchStateException("OPEN_STOPS",
                    "%d stops are still to be visited; deliver, fail or report them first".formatted(open));
        }
        return new Route(id, scenarioId, serviceDate, vehicleId, vehicleName, plate, driverId, driverName, depotId,
                depotName, depot, returnDepotId, returnDepotName, returnDepot, RouteStatus.COMPLETED, plannedStart, plannedEnd, plannedDistanceMeters,
                startedAt, at, odometerStartKm, odometerKm, cashCountedCents, cashClosedAt, cashNotes, currency,
                version);
    }

    /**
     * The office ends a route the driver could not (or forgot to) finish, once its open stops are closed. Works on
     * a route that never left too.
     *
     * @param stops the route's stops: none may still be waiting for a visit
     */
    public Route closedByOffice(Instant at, List<Stop> stops) {
        if (status == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "The route is already finished");
        }
        if (stops.stream().anyMatch(stop -> stop.status().isOpen())) {
            throw new DispatchStateException("OPEN_STOPS", "Close the open stops before the route");
        }
        return new Route(id, scenarioId, serviceDate, vehicleId, vehicleName, plate, driverId, driverName, depotId,
                depotName, depot, returnDepotId, returnDepotName, returnDepot, RouteStatus.COMPLETED, plannedStart, plannedEnd, plannedDistanceMeters,
                startedAt, at, odometerStartKm, odometerEndKm, cashCountedCents, cashClosedAt, cashNotes, currency,
                version);
    }

    /**
     * The driver counts the cash at the end of the day; counting again replaces the count.
     */
    public Route cashCounted(long countedCents, String notes, Instant at) {
        if (status == RouteStatus.ASSIGNED) {
            throw new DispatchStateException("ROUTE_NOT_STARTED", "Start the route before counting its cash");
        }
        if (countedCents < 0) {
            throw new InvalidDispatchException("The cash counted cannot be negative");
        }
        return new Route(id, scenarioId, serviceDate, vehicleId, vehicleName, plate, driverId, driverName, depotId,
                depotName, depot, returnDepotId, returnDepotName, returnDepot, status, plannedStart, plannedEnd, plannedDistanceMeters, startedAt, completedAt,
                odometerStartKm, odometerEndKm, countedCents, at, Texts.limited(notes, 500), currency, version);
    }

    public void requireStarted() {
        switch (status) {
            case STARTED -> {
                // Visits happen only on a route on the street
            }
            case ASSIGNED -> throw new DispatchStateException("ROUTE_NOT_STARTED", "Start the route first");
            case COMPLETED -> throw new DispatchStateException("ROUTE_COMPLETED", "The route is already finished");
        }
    }

    private void requireStatus(RouteStatus expected, String action) {
        if (status != expected) {
            throw new DispatchStateException("ROUTE_STATE", "Only a %s route can be %s; this one is %s"
                    .formatted(expected, action, status));
        }
    }

    private static void checkOdometer(Integer km) {
        if (km != null && (km < 0 || km > MAX_ODOMETER_KM)) {
            throw new InvalidDispatchException("The odometer reading is not valid");
        }
    }
}
