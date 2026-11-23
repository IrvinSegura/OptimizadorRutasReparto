package com.irvinsegura.routeplanner.notifications.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * The store's own link: its suggested order, its orders and deliveries, and reporting a problem. One per place, so
 * it keeps working from one order to the next. The token is the only credential, so it is long and random; the link
 * stops working if the store does not hear from the organization for {@link #VALID_FOR}.
 */
public record StoreLink(UUID organizationId, UUID locationId, String token, Instant expiresAt) {

    public static final Duration VALID_FOR = Duration.ofDays(60);

    public boolean expired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
