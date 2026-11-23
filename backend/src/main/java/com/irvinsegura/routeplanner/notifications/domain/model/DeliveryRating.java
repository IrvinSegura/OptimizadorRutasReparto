package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidRatingException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a customer thought of a delivery, given once from the tracking page.
 *
 * @param score 1 to 5 stars
 * @param comment null when the customer wrote nothing
 */
public record DeliveryRating(UUID stopId, UUID routeId, LocalDate serviceDate, int score, String comment,
        Instant createdAt) {

    public static final int MAX_COMMENT = 500;

    public DeliveryRating {
        if (score < 1 || score > 5) {
            throw new InvalidRatingException("The score goes from 1 to 5");
        }
        comment = comment == null || comment.isBlank() ? null : comment.strip();
        if (comment != null && comment.length() > MAX_COMMENT) {
            throw new InvalidRatingException("The comment is up to %d characters".formatted(MAX_COMMENT));
        }
    }
}
