package com.irvinsegura.routeplanner.customers;

import java.util.UUID;

/**
 * A customer location, identified.
 */
public record LocationRef(UUID customerId, UUID locationId, String customerCode, String customerName) {
}
