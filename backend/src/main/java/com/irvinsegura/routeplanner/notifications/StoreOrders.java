package com.irvinsegura.routeplanner.notifications;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What the store's own page does with its suggested order: read it, confirm it (with the same or other quantities)
 * or skip it this time. Notifications owns the page and its link; the module that takes orders implements this, so
 * the dependency goes from that module to this one. The caller has already resolved which place the link belongs
 * to; an offer of another place is never found. The organization must be bound.
 */
public interface StoreOrders {

    /**
     * The place's latest offer whose delivery day has not passed, answered or not.
     */
    Optional<StoreOffer> currentOffer(UUID locationId);

    /**
     * Turns the offer into an order for its delivery day, or changes that order while the offer is open.
     *
     * @param quantities per capacity dimension, in base units; at least one above zero
     */
    StoreOffer confirm(UUID locationId, UUID offerId, List<Long> quantities);

    /**
     * "Not this time": no order for that day, and the one confirmed before is cancelled.
     */
    StoreOffer decline(UUID locationId, UUID offerId);

    /**
     * @param suggested per capacity dimension of the organization, in base units
     * @param status OFFERED, CONFIRMED, DECLINED or EXPIRED (offered and not answered in time)
     * @param ordered what the store confirmed; null until then
     * @param orderRef the order's short reference, like AP-261116-004, once confirmed
     * @param open whether the store can still answer or change its answer
     */
    record StoreOffer(UUID id, LocalDate deliveryDate, List<Long> suggested, List<Long> ordered, String status,
            String orderRef, Instant respondBy, boolean open) {

        public StoreOffer {
            suggested = List.copyOf(suggested);
            ordered = ordered == null ? null : List.copyOf(ordered);
        }
    }
}
