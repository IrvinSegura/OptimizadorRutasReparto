package com.irvinsegura.routeplanner.dispatch;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Something changed on a route of the day. Published in the transaction that made the change.
 */
public sealed interface DispatchEvent {

    UUID organizationId();

    UUID routeId();

    LocalDate serviceDate();

    /**
     * The routes of a published plan are ready for their drivers.
     */
    record RoutesCreated(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID scenarioId)
            implements DispatchEvent {
    }

    record RouteStarted(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID driverId)
            implements DispatchEvent {
    }

    record RouteCompleted(UUID organizationId, UUID routeId, LocalDate serviceDate) implements DispatchEvent {
    }

    record StopArrived(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId)
            implements DispatchEvent {
    }

    /**
     * @param status DELIVERED or PARTIALLY_DELIVERED
     * @param outsideGeofence recorded farther from the customer than the organization's geofence
     */
    record StopCompleted(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String status,
            boolean outsideGeofence) implements DispatchEvent {
    }

    /**
     * @param byOffice the office recorded it (closing a route the driver left open), so nobody needs an alert
     */
    record StopFailed(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String reason,
            boolean byOffice) implements DispatchEvent {

        public StopFailed(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String reason) {
            this(organizationId, routeId, serviceDate, stopId, reason, false);
        }
    }

    record StopSkipped(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId)
            implements DispatchEvent {
    }

    /**
     * A pending stop moved from one route to another; {@link #routeId()} is where it went.
     */
    record StopReassigned(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, UUID fromRouteId)
            implements DispatchEvent {
    }

    /**
     * The office put the stops still ahead in a new order.
     *
     * @param moved how many stops changed place
     */
    record StopsResequenced(UUID organizationId, UUID routeId, LocalDate serviceDate, int moved)
            implements DispatchEvent {
    }

    /**
     * The office put a last-minute order on the route as a new stop.
     */
    record StopAdded(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String customerName)
            implements DispatchEvent {
    }

    record StopCancelled(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String customerName,
            List<UUID> orderIds) implements DispatchEvent {
    }

    /**
     * The customer told the driver something from their tracking page; it is now one of the stop's notes.
     */
    record StopNoteAdded(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID stopId, String note)
            implements DispatchEvent {
    }

    record BreakStarted(UUID organizationId, UUID routeId, LocalDate serviceDate, Instant startedAt)
            implements DispatchEvent {
    }

    /**
     * The driver checked the truck before leaving.
     *
     * @param failedItems what was not right (TIRES, LIGHTS, BRAKES, FLUIDS, FUEL, DOCUMENTS, CARGO_AREA); empty when
     *        everything was
     */
    record VehicleChecked(UUID organizationId, UUID routeId, LocalDate serviceDate, List<String> failedItems,
            String notes) implements DispatchEvent {

        public VehicleChecked {
            failedItems = List.copyOf(failedItems);
        }
    }

    record BreakEnded(UUID organizationId, UUID routeId, LocalDate serviceDate, Instant startedAt, Instant endedAt)
            implements DispatchEvent {
    }

    record IncidentReported(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID incidentId, String kind)
            implements DispatchEvent {
    }

    record IncidentResolved(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID incidentId)
            implements DispatchEvent {
    }

    /**
     * A message in an incident's thread.
     *
     * @param fromOffice the office wrote it, so the driver hears of it; otherwise the driver did
     */
    record IncidentMessagePosted(UUID organizationId, UUID routeId, LocalDate serviceDate, UUID incidentId,
            boolean fromOffice, String body) implements DispatchEvent {
    }

    record CashCounted(UUID organizationId, UUID routeId, LocalDate serviceDate, long countedCents)
            implements DispatchEvent {
    }
}
