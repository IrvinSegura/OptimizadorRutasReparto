package com.irvinsegura.routeplanner.planning.domain.model;

import java.util.UUID;

/**
 * @param reason {@code LOCATION_NOT_CONFIRMED}: the location has no trusted point on the map
 */
public record SkippedOrder(UUID orderId, String orderRef, String customerName, String reason) {
}
