package com.irvinsegura.routeplanner.customers.domain.model;

import java.util.List;
import java.util.UUID;

/**
 * Locations were saved without a point; geocoding them happens after the transaction, in the background.
 */
public record LocationsAwaitingGeocoding(UUID organizationId, List<UUID> locationIds) {
}
