package com.irvinsegura.routeplanner.customers.domain.port;

import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Locations of the bound organization's customers.
 */
public interface LocationRepository {

    void insert(CustomerLocation location);

    void update(CustomerLocation location);

    /** An active location. */
    Optional<CustomerLocation> findById(UUID id);

    /** Active locations of a customer, oldest first: the first one is the main location. */
    List<CustomerLocation> findByCustomer(UUID customerId);

    /** The main (oldest active) location of each customer that has one. */
    Map<UUID, CustomerLocation> mainLocations(Collection<UUID> customerIds);

    /** Locations by id, archived ones included. */
    List<CustomerLocation> findByIds(Collection<UUID> ids);

    /**
     * Active locations of active customers, oldest first.
     *
     * @param ids only these; null for all of them
     */
    List<CustomerLocation> active(Collection<UUID> ids);

    /** Active locations of active customers waiting for a person to check their point, oldest first. */
    List<CustomerLocation> needingReview(int limit);

    int countNeedingReview();

    void archive(UUID id, Instant at);
}
