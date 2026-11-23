package com.irvinsegura.routeplanner.notifications.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Something on the street a dispatcher should look at, until someone acknowledges it.
 *
 * @param stopId null for an alert about the route as a whole
 * @param dedupeKey what makes two announcements the same alert, see the factories
 * @param minutesLate RUNNING_LATE only
 * @param distanceMeters OFF_ROUTE (from the planned path) and OUTSIDE_GEOFENCE only; null when unknown
 * @param reason STOP_FAILED: the failure reason code; CUSTOMER_REQUEST: the kind of request; VEHICLE_CHECK: the items
 *        that were not right, comma-separated
 * @param detail CUSTOMER_REQUEST: what the customer wrote, with the day they asked for when there is one;
 *        VEHICLE_CHECK: the driver's notes
 * @param resolvedAt when it stopped mattering by itself (its stop closed, the route ended); null while it matters
 */
public record DispatchAlert(UUID id, LocalDate serviceDate, UUID routeId, UUID stopId, Kind kind, String dedupeKey,
        String vehicleName, String customerName, Integer minutesLate, Integer distanceMeters, String reason,
        String detail, Instant createdAt, Instant acknowledgedAt, UUID acknowledgedBy, Instant resolvedAt) {

    public enum Kind {
        /** The estimate misses every receiving window of the customer. */
        RUNNING_LATE,
        /** The truck left the planned path. */
        OFF_ROUTE,
        /** The delivery was recorded away from the customer's place. */
        OUTSIDE_GEOFENCE,
        /** The driver could not deliver. */
        STOP_FAILED,
        /** The customer asked something from their tracking page. */
        CUSTOMER_REQUEST,
        /** The driver found something wrong when checking the truck before leaving. */
        VEHICLE_CHECK
    }

    /** Once per stop: a stop that recovers and falls behind again is still the same delay. */
    public static DispatchAlert runningLate(UUID id, LocalDate date, UUID routeId, UUID stopId, String vehicle,
            String customer, int minutesLate, Instant now) {
        return new DispatchAlert(id, date, routeId, stopId, Kind.RUNNING_LATE, lateKey(stopId), vehicle, customer,
                minutesLate, null, null, null, now, null, null, null);
    }

    /** Once per leg: a truck that leaves the path twice on the way to the same customer is one detour. */
    public static DispatchAlert offRoute(UUID id, LocalDate date, UUID routeId, UUID nextStopId, String vehicle,
            String customer, int distanceMeters, Instant now) {
        return new DispatchAlert(id, date, routeId, nextStopId, Kind.OFF_ROUTE,
                "detour:" + routeId + ":" + (nextStopId == null ? "return" : nextStopId), vehicle, customer, null,
                distanceMeters, null, null, now, null, null, null);
    }

    public static DispatchAlert outsideGeofence(UUID id, LocalDate date, UUID routeId, UUID stopId, String vehicle,
            String customer, Integer distanceMeters, Instant now) {
        return new DispatchAlert(id, date, routeId, stopId, Kind.OUTSIDE_GEOFENCE, "geofence:" + stopId, vehicle,
                customer, null, distanceMeters, null, null, now, null, null, null);
    }

    public static DispatchAlert stopFailed(UUID id, LocalDate date, UUID routeId, UUID stopId, String vehicle,
            String customer, String reason, Instant now) {
        return new DispatchAlert(id, date, routeId, stopId, Kind.STOP_FAILED, "failed:" + stopId, vehicle, customer,
                null, null, reason, null, now, null, null, null);
    }

    /** Once per route: the driver checks the truck once before leaving. */
    public static DispatchAlert vehicleCheck(UUID id, LocalDate date, UUID routeId, String vehicle,
            java.util.List<String> failedItems, String notes, Instant now) {
        return new DispatchAlert(id, date, routeId, null, Kind.VEHICLE_CHECK, "check:" + routeId, vehicle, null, null,
                null, String.join(",", failedItems), notes, now, null, null, null);
    }

    /** One per request: each thing the customer asks is worth a look. */
    public static DispatchAlert customerRequest(UUID id, LocalDate date, UUID routeId, UUID stopId, String vehicle,
            String customer, UUID requestId, String requestKind, String detail, Instant now) {
        return new DispatchAlert(id, date, routeId, stopId, Kind.CUSTOMER_REQUEST, REQUEST_KEY + requestId, vehicle,
                customer, null, null, requestKind, detail, now, null, null, null);
    }

    /** The prefix of a customer request's alert key; the request's id follows. */
    public static final String REQUEST_KEY = "request:";

    /**
     * @return the request a CUSTOMER_REQUEST alert is about
     */
    public UUID requestId() {
        return kind == Kind.CUSTOMER_REQUEST && dedupeKey != null && dedupeKey.startsWith(REQUEST_KEY)
                ? UUID.fromString(dedupeKey.substring(REQUEST_KEY.length())) : null;
    }

    public boolean acknowledged() {
        return acknowledgedAt != null;
    }

    /**
     * Whether it closes by itself once its stop is closed: a delay or a detour only matters while the truck is still
     * on its way there.
     */
    public boolean closesWithStop() {
        return kind == Kind.RUNNING_LATE || kind == Kind.OFF_ROUTE;
    }

    /** Still waiting on someone: neither seen nor closed by itself. */
    public boolean pending() {
        return acknowledgedAt == null && resolvedAt == null;
    }

    /** The key of a stop's late alert. */
    public static String lateKey(UUID stopId) {
        return "late:" + stopId;
    }
}
