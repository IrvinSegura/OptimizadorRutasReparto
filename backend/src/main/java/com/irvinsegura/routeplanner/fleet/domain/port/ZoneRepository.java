package com.irvinsegura.routeplanner.fleet.domain.port;

import com.irvinsegura.routeplanner.fleet.domain.model.RestrictedZone;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's restricted zones. Archived zones are hidden from every finder.
 */
public interface ZoneRepository {

    void insert(RestrictedZone zone);

    void update(RestrictedZone zone);

    Optional<RestrictedZone> find(UUID id);

    List<RestrictedZone> all();

    void archive(UUID id, Instant at);

    /** Whether the corners, in order, draw a polygon that does not cross itself. */
    boolean isSimpleShape(List<GeoPoint> area);

    /** The zones each point lies in, edge included; points in none are left out. */
    Map<GeoPoint, List<RestrictedZone>> containing(Collection<GeoPoint> points);
}
