package com.irvinsegura.routeplanner.notifications;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tells a store about its suggested order, on the channels it has, with the store's own link. Joins the caller's
 * transaction, so the notice is queued only if the offer is saved; the delivery job sends it within moments. The
 * organization must be bound.
 */
public interface StoreNotices {

    /**
     * @param offerId the notice is sent once per offer and channel
     * @param quantities per capacity dimension of the organization, in base units
     * @param respondBy until when the store can answer
     * @return how many notices were queued; none when the store has neither WhatsApp nor email
     */
    int queueSuggestedOrder(UUID offerId, UUID locationId, List<Long> quantities, Instant respondBy);
}
