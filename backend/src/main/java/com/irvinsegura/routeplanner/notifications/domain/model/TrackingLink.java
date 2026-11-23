package com.irvinsegura.routeplanner.notifications.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * The link a customer receives to follow their stop. The token is the only credential, so it is long and random;
 * the link stops working a month after the delivery.
 */
public record TrackingLink(UUID organizationId, UUID stopId, UUID routeId, String token, Instant expiresAt) {

    /**
     * How long after the day of the delivery the customer can still open the page, rate it and see the receipt: long
     * enough to settle an invoice or a complaint about the delivery.
     */
    public static final int DAYS_OPEN_AFTER = 30;

    public static Instant expiryFor(LocalDate serviceDate, ZoneId zone) {
        return serviceDate.plusDays(DAYS_OPEN_AFTER + 1L).atStartOfDay(zone).toInstant();
    }

    public boolean expired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
