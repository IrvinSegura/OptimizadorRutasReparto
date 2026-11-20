package com.irvinsegura.routeplanner.customers;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may read about customers. The organization must be bound.
 */
public interface CustomerQueries {

    /**
     * Locations by id, archived ones included (an old order may still point at one). Unknown ids are left out.
     */
    Map<UUID, LocationDetails> locations(Collection<UUID> locationIds);

    /**
     * Locations still in use, of customers still in use, in the order they were added; archived ones are left out.
     *
     * @param locationIds only these; null for every active location
     */
    Map<UUID, LocationDetails> activeLocations(Collection<UUID> locationIds);

    /**
     * The main (first) location of each active customer, by customer code. Unknown codes are left out.
     */
    Map<String, LocationRef> mainLocationsByCode(Collection<String> customerCodes);

    /**
     * The location if it belongs to that customer and is active.
     */
    Optional<LocationRef> activeLocation(UUID customerId, UUID locationId);

    /**
     * Customers whose name (accents aside) or code contains every word of the text, archived ones included: an old
     * order still belongs to them.
     *
     * @param limit at most this many, best first (codes that start with the text, then by name)
     */
    java.util.List<UUID> idsMatching(String text, int limit);
}
