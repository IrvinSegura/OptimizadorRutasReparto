package com.irvinsegura.routeplanner.sales.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The suggested order one store was sent for one delivery day, and what it answered.
 *
 * @param suggested per capacity dimension, in base units, as the forecast expected it
 * @param ordered what the store confirmed; null until it does
 * @param confidence the forecast's: HIGH, MEDIUM or LOW
 * @param respondBy after this the store can no longer answer or change its answer
 */
public record AutoOrderOffer(UUID id, UUID locationId, UUID customerId, LocalDate deliveryDate, List<Long> suggested,
        List<Long> ordered, String confidence, Status status, UUID orderId, String orderRef, Instant respondBy,
        Instant createdAt, Instant answeredAt) {

    public enum Status {
        OFFERED, CONFIRMED, DECLINED
    }

    public AutoOrderOffer {
        suggested = List.copyOf(suggested);
        ordered = ordered == null ? null : List.copyOf(ordered);
    }

    public static AutoOrderOffer offer(UUID id, UUID locationId, UUID customerId, LocalDate deliveryDate,
            List<Long> suggested, String confidence, Instant respondBy, Instant now) {
        return new AutoOrderOffer(id, locationId, customerId, deliveryDate, suggested, null, confidence,
                Status.OFFERED, null, null, respondBy, now, null);
    }

    public boolean open(Instant now) {
        return now.isBefore(respondBy);
    }

    /** OFFERED, CONFIRMED, DECLINED, or EXPIRED for an offer nobody answered in time. */
    public String statusAt(Instant now) {
        return status == Status.OFFERED && !open(now) ? "EXPIRED" : status.name();
    }
}
