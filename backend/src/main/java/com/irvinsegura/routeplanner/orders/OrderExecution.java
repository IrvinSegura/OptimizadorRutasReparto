package com.irvinsegura.routeplanner.orders;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * What dispatch changes on orders as drivers deliver them. Joins the caller's transaction and the organization must
 * be bound. Every call is idempotent: an order already in the target state is left alone, so a repeated driver action
 * changes nothing.
 */
public interface OrderExecution {

    enum Outcome {
        DELIVERED,
        PARTIALLY_DELIVERED,
        FAILED
    }

    /**
     * Planned orders leave the depot on a started route.
     *
     * @return the orders found pending: their plan was withdrawn while the route was still in the depot
     */
    List<UUID> markInTransit(Collection<UUID> orderIds);

    /**
     * Orders in transit whose stop moved to a route still in the depot are planned again: that route takes them out
     * when it starts, and withdrawing its plan releases them like any planned order.
     */
    void markBackInDepot(Collection<UUID> orderIds);

    /**
     * The driver's result for an order; a planned order goes through in transit first. A cancelled order stays
     * cancelled, so it never blocks the rest of its stop.
     *
     * @param cause a short code for the history, e.g. {@code STOP_DELIVERED}
     * @throws com.irvinsegura.routeplanner.orders.domain.model.OrderStateException if it already has another result
     */
    void markOutcome(UUID orderId, Outcome outcome, String cause);

    /**
     * The dispatcher took the orders off the day: planned ones are pending again, those in transit failed. Either way
     * they can be rescheduled.
     */
    void release(Collection<UUID> orderIds, String cause);
}
