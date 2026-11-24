package com.irvinsegura.routeplanner.orders;

import java.time.LocalDate;
import java.util.Collection;
import java.util.UUID;

/**
 * What planning changes on orders when a plan is published or withdrawn. Joins the caller's transaction, so the
 * orders change together with the plan. The organization must be bound.
 */
public interface OrderPlanning {

    /**
     * Pending orders become planned; orders already planned stay so.
     *
     * @param serviceDate the day of the plan: an order moved to another day meanwhile is not planned for this one
     * @throws com.irvinsegura.routeplanner.orders.domain.model.OrderStateException if one was cancelled, moved to
     *         another day or is past planning meanwhile
     */
    void markPlanned(LocalDate serviceDate, Collection<UUID> orderIds);

    /**
     * Planned orders go back to pending; others are left as they are.
     */
    void markUnplanned(Collection<UUID> orderIds);
}
