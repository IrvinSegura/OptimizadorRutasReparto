package com.irvinsegura.routeplanner.notifications;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What customers thought of their deliveries, for reports. The organization must be bound.
 */
public interface DeliveryRatings {

    /**
     * Every rating given to a stop served between two days, both included.
     */
    List<Rating> ratingsBetween(LocalDate from, LocalDate to);

    /**
     * @param score 1 to 5 stars
     */
    record Rating(UUID stopId, UUID routeId, LocalDate serviceDate, int score) {
    }
}
