package com.irvinsegura.routeplanner.fleet.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Something archived, with what stands in the way of bringing it back.
 *
 * @param detail the plate of a vehicle, the phone of a driver; null for a depot
 * @param depotArchived a vehicle whose depot is archived too: the depot comes back first
 * @param plateTaken a vehicle whose plate an active vehicle has now
 */
public record ArchivedItem(Catalog catalog, UUID id, String name, String detail, Instant archivedAt,
        boolean depotArchived, boolean plateTaken) {
}
