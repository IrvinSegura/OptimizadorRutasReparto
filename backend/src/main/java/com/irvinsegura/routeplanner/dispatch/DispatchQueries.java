package com.irvinsegura.routeplanner.dispatch;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may read about the routes of a day. The organization must be bound.
 */
public interface DispatchQueries {

    /**
     * The route the driver is driving on that day, if one is started.
     */
    Optional<TrackedRoute> startedRouteOf(UUID driverId, LocalDate date);

    Optional<TrackedRoute> route(UUID routeId);

    List<TrackedRoute> routesOn(LocalDate date);

    /**
     * The route a stop belongs to, cancelled stops included in the lookup but not in the route's stops.
     */
    Optional<TrackedRoute> routeOfStop(UUID stopId);

    /**
     * A stop the office took off its route, so the customer's link can say it was cancelled; empty when the stop is
     * unknown or not cancelled.
     */
    Optional<TrackedStop> cancelledStop(UUID stopId);

    /**
     * What the customer of a finished stop gets as a receipt: who received, what was paid and the proof's photos and
     * signature, with links that work for a few minutes. Empty until the driver records the proof.
     */
    Optional<DeliveryReceipt> receiptOf(UUID stopId);

    /**
     * The orders a stop carries and what happened to each; empty when the stop is unknown.
     */
    List<StopOrderOutcome> ordersOf(UUID stopId);

    /**
     * The visits to a customer's place on routes between two days, latest first, cancelled ones left out.
     */
    List<LocationVisit> visitsTo(UUID locationId, LocalDate from, LocalDate to, int limit);

    /**
     * Every route of the days between two dates, both included, in any status.
     */
    List<UUID> routeIdsBetween(LocalDate from, LocalDate to);

    /**
     * How a route went, for reports: what was planned and what happened at each stop. Cancelled stops are left out.
     */
    Optional<RouteOutcome> outcome(UUID routeId);

    /**
     * @param status ASSIGNED, STARTED or COMPLETED
     * @param odometerStartKm null when the driver did not write it down; likewise the end
     */
    record RouteOutcome(UUID id, UUID scenarioId, LocalDate serviceDate, UUID vehicleId, String vehicleName,
            UUID driverId, String driverName, String status, Instant plannedStart, Instant plannedEnd,
            Instant startedAt, Instant completedAt, long plannedDistanceMeters, Integer odometerStartKm,
            Integer odometerEndKm, List<StopOutcome> stops) {

        public RouteOutcome {
            stops = List.copyOf(stops);
        }
    }

    /**
     * @param status PENDING, ARRIVED, DELIVERED, PARTIALLY_DELIVERED, FAILED or SKIPPED
     * @param windows empty receives at any time
     * @param customerCode null when the plan did not have it
     * @param failureReason why it was not delivered; null unless it failed
     * @param shortDelivered some order was rejected or only partly delivered
     * @param delivery the quantities the plan put on the truck for it, in the organization's capacity dimensions
     * @param outsideGeofence the proof was recorded away from the customer; null without a proof
     */
    record StopOutcome(UUID id, int sequence, UUID locationId, String customerCode, String customerName,
            GeoPoint point, String status, List<TimeWindow> windows, Instant plannedArrival, int serviceSeconds,
            Instant arrivedAt, Instant completedAt, String failureReason, boolean shortDelivered,
            List<Long> delivery, Boolean outsideGeofence, GeoPoint proofPoint) {

        public StopOutcome {
            windows = List.copyOf(windows);
            delivery = List.copyOf(delivery);
        }
    }

    /**
     * @param status as {@link TrackedStop#status()}
     * @param orderRefs the references of the stop's orders, those without one left out
     */
    record LocationVisit(UUID stopId, UUID routeId, LocalDate serviceDate, String status, Instant plannedArrival,
            Instant completedAt, List<String> orderRefs) {

        public LocationVisit {
            orderRefs = List.copyOf(orderRefs);
        }
    }

    /**
     * @param orderRef null when the order has no reference
     * @param outcome DELIVERED, PARTIALLY_DELIVERED or REJECTED; null while the stop is open
     * @param reason why it was rejected or short: the driver's words, or the stop's failure reason
     *     (CUSTOMER_CLOSED, NO_ACCESS...) when the whole stop failed
     */
    record StopOrderOutcome(UUID orderId, String orderRef, String outcome, String reason) {
    }

    /**
     * @param outcome DELIVERED, PARTIALLY_DELIVERED or REJECTED; null if the driver did not mark the order
     * @param orderRef null when the order has no reference
     */
    record ReceiptOrder(String orderRef, String outcome, String reason) {
    }

    /**
     * @param paymentMethod CASH, TRANSFER, CARD or CREDIT; null when nothing was collected
     * @param delivery the stop's quantities as the plan had them, in the organization's capacity dimensions
     */
    record DeliveryReceipt(String receivedBy, Instant recordedAt, long amountDueCents, long amountCollectedCents,
            String paymentMethod, String currency, int returnedContainers, List<Long> delivery,
            List<ReceiptOrder> orders, URI signatureUrl, List<URI> photoUrls) {

        public DeliveryReceipt {
            delivery = List.copyOf(delivery);
            orders = List.copyOf(orders);
            photoUrls = List.copyOf(photoUrls);
        }
    }

    /**
     * @param status ASSIGNED, STARTED or COMPLETED
     * @param endDepot where it ends the day: {@code depot} unless it returns to another
     * @param stops in visiting order, cancelled stops left out
     */
    record TrackedRoute(UUID id, LocalDate serviceDate, UUID vehicleId, String vehicleName, UUID driverId,
            String driverName, String status, GeoPoint depot, GeoPoint endDepot, Instant plannedStart, Instant plannedEnd,
            Instant startedAt, List<TrackedStop> stops) {

        public TrackedRoute {
            stops = List.copyOf(stops);
        }
    }

    /**
     * @param open still to be visited (pending, arrived or skipped)
     * @param windows empty receives at any time
     * @param locationId the customer's place, to look up how to reach the customer
     * @param address as the plan had it
     * @param phone the customer's phone as the plan had it, null when unknown
     * @param orderRefs the references of the stop's orders, those without one left out
     * @param failureReason why it was not delivered (CUSTOMER_CLOSED, NO_ACCESS...); null unless it failed
     */
    record TrackedStop(UUID id, int sequence, String customerName, GeoPoint point, String status, boolean open,
            Instant plannedArrival, int serviceSeconds, List<TimeWindow> windows, Instant arrivedAt,
            Instant completedAt, UUID locationId, String address, String phone, List<String> orderRefs,
            String failureReason) {

        public TrackedStop {
            windows = List.copyOf(windows);
            orderRefs = List.copyOf(orderRefs);
        }
    }
}
