package com.irvinsegura.routeplanner.orders;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may read about orders. The organization must be bound.
 */
public interface OrderQueries {

    /**
     * The orders a plan for the day is made of: pending ones and those already on a published plan, oldest first.
     */
    List<PlannableOrder> plannableOn(LocalDate date);

    /**
     * The order while it is pending, i.e. on no route yet; empty if it is unknown or in any other state.
     */
    Optional<PlannableOrder> pending(UUID orderId);

    /**
     * What customers asked for between the dates, both included, one entry per order by day: orders in every state
     * but cancelled count, since a failed delivery was still wanted; pickups ask for nothing and are left out.
     */
    List<OrderedDemand> demandBetween(LocalDate from, LocalDate to);

    /**
     * @param demand per capacity dimension of the organization, in base units
     */
    record OrderedDemand(UUID customerId, UUID locationId, LocalDate serviceDate, List<Long> demand) {

        public OrderedDemand {
            demand = List.copyOf(demand);
        }
    }
}
