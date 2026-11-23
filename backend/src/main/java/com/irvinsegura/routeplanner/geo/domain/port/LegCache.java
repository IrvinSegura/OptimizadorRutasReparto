package com.irvinsegura.routeplanner.geo.domain.port;

import com.irvinsegura.routeplanner.geo.domain.model.Leg;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Legs already computed by an engine. Keys are rounded coordinates only, so the cache holds no customer data and is
 * shared by all organizations.
 */
public interface LegCache {

    /** Every cached leg between any two of the places. */
    List<Leg> find(RoutingEngine engine, Collection<String> placeKeys);

    /** Saves new legs; a leg another request saved meanwhile is left as it is. */
    void save(RoutingEngine engine, Collection<Leg> legs);

    /** Deletes legs computed before a time, of any engine. */
    int deleteOlderThan(Instant before);
}
