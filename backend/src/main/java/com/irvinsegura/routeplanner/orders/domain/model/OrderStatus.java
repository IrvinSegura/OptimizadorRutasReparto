package com.irvinsegura.routeplanner.orders.domain.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where an order is in its life. Rescheduling (failed or pending to pending on another day) is handled by
 * {@link Order#rescheduledTo}.
 */
public enum OrderStatus {
    PENDING,
    /** On a published plan. */
    PLANNED,
    IN_TRANSIT,
    DELIVERED,
    PARTIALLY_DELIVERED,
    FAILED,
    CANCELLED;

    public boolean canMoveTo(OrderStatus target) {
        return switch (this) {
            case PENDING -> target == PLANNED || target == CANCELLED;
            case PLANNED -> target == PENDING || target == IN_TRANSIT || target == CANCELLED;
            // Back to planned: its stop moved to a route still in the depot, which takes it out again when it starts
            case IN_TRANSIT -> target == DELIVERED || target == PARTIALLY_DELIVERED || target == FAILED
                    || target == PLANNED;
            case FAILED -> target == PENDING;
            case DELIVERED, PARTIALLY_DELIVERED, CANCELLED -> false;
        };
    }

    /** The orders a plan for a day is made of. */
    public static Set<OrderStatus> plannable() {
        return EnumSet.of(PENDING, PLANNED);
    }
}
