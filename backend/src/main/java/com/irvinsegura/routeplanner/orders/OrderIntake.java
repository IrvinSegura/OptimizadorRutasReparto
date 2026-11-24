package com.irvinsegura.routeplanner.orders;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * How other modules capture orders, such as the one a sales rep takes in a store. Each order has the caller's
 * reference, so sending the same one again changes that order instead of adding another. Joins the caller's
 * transaction. The organization must be bound.
 */
public interface OrderIntake {

    /**
     * Creates the order under its reference, or changes it while it is still pending.
     *
     * @throws com.irvinsegura.routeplanner.orders.domain.model.OrderStateException if the order with that
     *         reference is already on a route, delivered or cancelled
     */
    CapturedOrder capture(OrderCapture capture);

    /**
     * Cancels the pending order with that reference; nothing happens if there is none or it is no longer pending.
     *
     * @return whether an order was cancelled
     */
    boolean withdraw(String externalRef, String reason);

    /**
     * @param externalRef unique within the organization, 1 to 60 letters, digits or {@code . _ / # -}
     * @param demand per capacity dimension of the organization, in base units
     * @param amountDueCents what the driver collects on delivery; null for nothing
     */
    record OrderCapture(String externalRef, UUID customerId, UUID locationId, LocalDate serviceDate,
            List<Long> demand, Long amountDueCents, String notes) {

        public OrderCapture {
            demand = List.copyOf(demand);
        }
    }

    /**
     * @param created whether this call created it, rather than changing the one that was there
     */
    record CapturedOrder(UUID orderId, String externalRef, LocalDate serviceDate, boolean created) {
    }
}
