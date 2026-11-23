package com.irvinsegura.routeplanner.integrations.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.DeliveryReceipt;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.RouteOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.StopOrderOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.StopOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.EventType;
import com.irvinsegura.routeplanner.tracking.TrackingAlert;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * What the business hears about, from what happened on the street: one message per order delivered or not, one per
 * route started or completed, one per stop running late. Each message's id comes from what happened, so the same
 * thing always gives the same id. The organization must be bound and a transaction open.
 */
@Component
class WebhookEvents {

    private final DispatchQueries dispatch;

    WebhookEvents(DispatchQueries dispatch) {
        this.dispatch = dispatch;
    }

    /** A message to send: its type, its id and what goes under {@code data}. */
    record Outgoing(EventType type, UUID eventId, Object data) {
    }

    /** The kinds of message an event can give, to skip the work when nobody listens to any. */
    static Set<EventType> typesOf(DispatchEvent event) {
        return switch (event) {
            case DispatchEvent.RouteStarted started -> Set.of(EventType.ROUTE_STARTED);
            case DispatchEvent.RouteCompleted completed -> Set.of(EventType.ROUTE_COMPLETED);
            case DispatchEvent.StopCompleted completed -> Set.of(EventType.ORDER_DELIVERED, EventType.ORDER_FAILED);
            case DispatchEvent.StopFailed failed -> Set.of(EventType.ORDER_FAILED);
            default -> Set.of();
        };
    }

    static Set<EventType> typesOf(TrackingAlert alert) {
        return alert instanceof TrackingAlert.StopRunningLate ? Set.of(EventType.STOP_RUNNING_LATE) : Set.of();
    }

    List<Outgoing> from(DispatchEvent event) {
        return switch (event) {
            case DispatchEvent.RouteStarted started -> route(EventType.ROUTE_STARTED, started.routeId());
            case DispatchEvent.RouteCompleted completed -> route(EventType.ROUTE_COMPLETED, completed.routeId());
            case DispatchEvent.StopCompleted completed -> orders(completed.stopId(), completed.serviceDate());
            case DispatchEvent.StopFailed failed -> orders(failed.stopId(), failed.serviceDate());
            default -> List.of();
        };
    }

    List<Outgoing> from(TrackingAlert alert) {
        if (!(alert instanceof TrackingAlert.StopRunningLate late)) {
            return List.of();
        }
        return dispatch.routeOfStop(late.stopId())
                .flatMap(route -> stopOf(route, late.stopId()).filter(TrackedStop::open)
                        .map(stop -> new Outgoing(EventType.STOP_RUNNING_LATE,
                                eventId(EventType.STOP_RUNNING_LATE, late.stopId()),
                                new LateStop(stop.id(), route.id(), route.serviceDate(), stop.customerName(),
                                        stop.address(), stop.plannedArrival(), late.eta(), stop.orderRefs()))))
                .map(List::of)
                .orElse(List.of());
    }

    /** A message to check that an endpoint answers; a new id every time. */
    static Outgoing ping() {
        return new Outgoing(EventType.PING, UUID.randomUUID(),
                new Ping("Prueba del planeador de rutas: si ves esto, el webhook funciona."));
    }

    private List<Outgoing> route(EventType type, UUID routeId) {
        Optional<RouteOutcome> outcome = dispatch.outcome(routeId);
        if (outcome.isEmpty()) {
            return List.of();
        }
        RouteOutcome route = outcome.get();
        List<StopOutcome> stops = route.stops();
        boolean completed = type == EventType.ROUTE_COMPLETED;
        Integer delivered = completed ? count(stops, "DELIVERED") + count(stops, "PARTIALLY_DELIVERED") : null;
        Integer failed = completed ? count(stops, "FAILED") : null;
        return List.of(new Outgoing(type, eventId(type, routeId), new RouteData(route.id(), route.serviceDate(),
                route.vehicleName(), route.driverName(), route.startedAt(), route.completedAt(), stops.size(),
                delivered, failed)));
    }

    private List<Outgoing> orders(UUID stopId, LocalDate serviceDate) {
        Optional<TrackedRoute> route = dispatch.routeOfStop(stopId);
        Optional<TrackedStop> stop = route.flatMap(found -> stopOf(found, stopId));
        if (stop.isEmpty()) {
            return List.of();
        }
        Optional<DeliveryReceipt> receipt = dispatch.receiptOf(stopId);
        List<Outgoing> outgoing = new ArrayList<>();
        for (StopOrderOutcome order : dispatch.ordersOf(stopId)) {
            if (order.outcome() == null) {
                continue;
            }
            EventType type = order.outcome().equals("REJECTED") ? EventType.ORDER_FAILED : EventType.ORDER_DELIVERED;
            TrackedStop at = stop.get();
            outgoing.add(new Outgoing(type, eventId(type, stopId, order.orderId()), new OrderData(order.orderId(),
                    order.orderRef(), order.outcome(), order.reason(), at.id(), at.customerName(), at.address(),
                    route.get().id(), serviceDate, at.completedAt(),
                    receipt.map(DeliveryReceipt::receivedBy).orElse(null),
                    receipt.map(DeliveryReceipt::amountCollectedCents).orElse(null),
                    receipt.map(DeliveryReceipt::currency).orElse(null),
                    receipt.map(DeliveryReceipt::paymentMethod).orElse(null))));
        }
        return outgoing;
    }

    private static Optional<TrackedStop> stopOf(TrackedRoute route, UUID stopId) {
        return route.stops().stream().filter(stop -> stop.id().equals(stopId)).findFirst();
    }

    private static int count(List<StopOutcome> stops, String status) {
        return (int) stops.stream().filter(stop -> stop.status().equals(status)).count();
    }

    static UUID eventId(EventType type, UUID... about) {
        StringBuilder name = new StringBuilder(type.value());
        for (UUID id : about) {
            name.append('|').append(id);
        }
        return UUID.nameUUIDFromBytes(name.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param outcome DELIVERED, PARTIALLY_DELIVERED or REJECTED
     * @param reason why it was rejected or short; for a failed stop, its reason (CUSTOMER_CLOSED, NO_ACCESS...)
     * @param amountCollectedCents what the driver collected at the stop, for all of its orders
     */
    record OrderData(UUID orderId, String orderRef, String outcome, String reason, UUID stopId, String customerName,
            String address, UUID routeId, LocalDate serviceDate, Instant completedAt, String receivedBy,
            Long amountCollectedCents, String currency, String paymentMethod) {
    }

    /** @param delivered stops delivered in whole or in part; only once completed, like {@code failed} */
    record RouteData(UUID routeId, LocalDate serviceDate, String vehicleName, String driverName, Instant startedAt,
            Instant completedAt, int stops, Integer delivered, Integer failed) {
    }

    record LateStop(UUID stopId, UUID routeId, LocalDate serviceDate, String customerName, String address,
            Instant plannedArrival, Instant eta, List<String> orderRefs) {
    }

    record Ping(String message) {
    }
}
