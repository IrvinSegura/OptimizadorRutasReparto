package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A visit to one place with its orders.
 */
public record Stop(
        UUID id,
        UUID routeId,
        int sequence,
        UUID locationId,
        String customerName,
        GeoPoint point,
        StopSnapshot snapshot,
        int serviceSeconds,
        long amountDueCents,
        Instant plannedArrival,
        Instant plannedDeparture,
        StopStatus status,
        Instant arrivedAt,
        Instant completedAt,
        FailureReason failureReason,
        String failureNotes,
        String cancelledReason,
        int version,
        List<StopOrder> orders) {

    public Stop {
        orders = List.copyOf(orders);
    }

    /**
     * Arriving twice keeps the first time.
     */
    public Stop arrived(Instant at) {
        if (status == StopStatus.ARRIVED) {
            return this;
        }
        requireOpen();
        return with(StopStatus.ARRIVED, arrivedAt == null ? at : arrivedAt, completedAt, failureReason,
                failureNotes, cancelledReason, routeId, sequence, orders);
    }

    /**
     * Delivered with each order's outcome; an order not mentioned was delivered in full. A stop where every order
     * was rejected failed.
     */
    public Stop delivered(Instant at, List<StopOrder> outcomes) {
        requireOpen();
        List<StopOrder> merged = orders.stream()
                .map(order -> outcomes.stream()
                        .filter(outcome -> outcome.orderId().equals(order.orderId()))
                        .findFirst()
                        .map(outcome -> new StopOrder(order.orderId(), order.orderRef(), outcome.outcome(),
                                Texts.limited(outcome.reason(), 200)))
                        .orElse(new StopOrder(order.orderId(), order.orderRef(), OrderOutcome.DELIVERED, null)))
                .toList();
        for (StopOrder outcome : outcomes) {
            if (orders.stream().noneMatch(order -> order.orderId().equals(outcome.orderId()))) {
                throw new InvalidDispatchException("Order %s is not on this stop".formatted(outcome.orderId()));
            }
            if (outcome.outcome() != OrderOutcome.DELIVERED && (outcome.reason() == null
                    || outcome.reason().isBlank())) {
                throw new InvalidDispatchException("Say why an order was not delivered in full");
            }
        }
        boolean all = merged.stream().allMatch(order -> order.outcome() == OrderOutcome.DELIVERED);
        boolean none = merged.stream().allMatch(order -> order.outcome() == OrderOutcome.REJECTED);
        StopStatus result = all ? StopStatus.DELIVERED : StopStatus.PARTIALLY_DELIVERED;
        if (none) {
            return with(StopStatus.FAILED, arrivedAt == null ? at : arrivedAt, at, FailureReason.ORDER_REJECTED,
                    null, cancelledReason, routeId, sequence, merged);
        }
        return with(result, arrivedAt == null ? at : arrivedAt, at, null, null, cancelledReason, routeId, sequence,
                merged);
    }

    public Stop failed(Instant at, FailureReason reason, String notes) {
        requireOpen();
        if (reason == null) {
            throw new InvalidDispatchException("Say why the stop failed");
        }
        List<StopOrder> rejected = orders.stream()
                .map(order -> new StopOrder(order.orderId(), order.orderRef(), OrderOutcome.REJECTED,
                        reason.name()))
                .toList();
        return with(StopStatus.FAILED, arrivedAt, at, reason, Texts.limited(notes, 500), cancelledReason, routeId,
                sequence, rejected);
    }

    public Stop skipped() {
        if (status == StopStatus.SKIPPED) {
            return this;
        }
        requireOpen();
        return with(StopStatus.SKIPPED, arrivedAt, completedAt, failureReason, failureNotes, cancelledReason,
                routeId, sequence, orders);
    }

    public Stop cancelled(String reason) {
        requireOpen();
        return with(StopStatus.CANCELLED, arrivedAt, completedAt, failureReason, failureNotes,
                Texts.limited(reason, 500), routeId, sequence, orders);
    }

    /**
     * Moved to the end of another route; it is visited as if it had not been touched.
     */
    public Stop movedTo(UUID newRouteId, int newSequence) {
        if (status != StopStatus.PENDING && status != StopStatus.SKIPPED) {
            throw new DispatchStateException("STOP_STATE",
                    "Only a stop nobody has reached yet can move to another route");
        }
        if (newRouteId.equals(routeId)) {
            throw new InvalidDispatchException("The stop is already on that route");
        }
        return with(StopStatus.PENDING, null, null, null, null, null, newRouteId, newSequence, orders);
    }

    public List<UUID> orderIds() {
        return orders.stream().map(StopOrder::orderId).toList();
    }

    private void requireOpen() {
        if (!status.isOpen()) {
            throw new DispatchStateException("STOP_STATE", "The stop is already %s".formatted(status));
        }
    }

    private Stop with(StopStatus newStatus, Instant newArrivedAt, Instant newCompletedAt,
            FailureReason newFailureReason, String newFailureNotes, String newCancelledReason, UUID newRouteId,
            int newSequence, List<StopOrder> newOrders) {
        return new Stop(id, newRouteId, newSequence, locationId, customerName, point, snapshot, serviceSeconds,
                amountDueCents, plannedArrival, plannedDeparture, newStatus, newArrivedAt, newCompletedAt,
                newFailureReason, newFailureNotes, newCancelledReason, version, newOrders);
    }
}
