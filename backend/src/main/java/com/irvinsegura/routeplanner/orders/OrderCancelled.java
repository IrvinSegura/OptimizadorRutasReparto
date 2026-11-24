package com.irvinsegura.routeplanner.orders;

import java.util.UUID;

/**
 * An order will not be delivered: plans that hold it should drop it.
 */
public record OrderCancelled(UUID organizationId, UUID orderId) {
}
