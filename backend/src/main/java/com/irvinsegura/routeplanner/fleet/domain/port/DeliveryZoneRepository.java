package com.irvinsegura.routeplanner.fleet.domain.port;

import com.irvinsegura.routeplanner.fleet.domain.model.DeliveryZone;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's delivery zones. Archived zones are hidden from every finder.
 */
public interface DeliveryZoneRepository {

    void insert(DeliveryZone zone);

    void update(DeliveryZone zone);

    Optional<DeliveryZone> find(UUID id);

    /** By name. */
    List<DeliveryZone> all();

    /** Including archived ones, to pick the next color. */
    int countEver();

    void archive(UUID id, Instant at);
}
