package com.irvinsegura.routeplanner.geo.infrastructure.persistence;

import com.irvinsegura.routeplanner.geo.domain.model.Leg;
import com.irvinsegura.routeplanner.geo.domain.port.LegCache;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLegCache implements LegCache {

    private final JdbcClient jdbc;

    JdbcLegCache(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Leg> find(RoutingEngine engine, Collection<String> placeKeys) {
        String[] keys = placeKeys.toArray(String[]::new);
        return jdbc.sql("""
                        SELECT from_key, to_key, seconds, meters FROM travel_legs_cache
                        WHERE engine = :engine AND profile = :profile AND map_version = :mapVersion
                          AND from_key = ANY(:keys) AND to_key = ANY(:keys)
                        """)
                .param("engine", engine.name())
                .param("profile", engine.profile())
                .param("mapVersion", engine.mapVersion())
                .param("keys", keys)
                .query((rs, row) -> new Leg(rs.getString("from_key"), rs.getString("to_key"), rs.getLong("seconds"),
                        rs.getLong("meters")))
                .list();
    }

    @Override
    public void save(RoutingEngine engine, Collection<Leg> legs) {
        if (legs.isEmpty()) {
            return;
        }
        // One statement for any number of legs: the arrays are unnested into rows
        jdbc.sql("""
                        INSERT INTO travel_legs_cache (engine, profile, map_version, from_key, to_key, seconds, meters,
                            created_at)
                        SELECT :engine, :profile, :mapVersion, leg.from_key, leg.to_key, leg.seconds, leg.meters, now()
                        FROM unnest(:fromKeys::text[], :toKeys::text[], :seconds::bigint[], :meters::bigint[])
                            AS leg(from_key, to_key, seconds, meters)
                        ON CONFLICT (engine, profile, map_version, from_key, to_key) DO NOTHING
                        """)
                .param("engine", engine.name())
                .param("profile", engine.profile())
                .param("mapVersion", engine.mapVersion())
                .param("fromKeys", legs.stream().map(Leg::fromKey).toArray(String[]::new))
                .param("toKeys", legs.stream().map(Leg::toKey).toArray(String[]::new))
                .param("seconds", legs.stream().map(Leg::seconds).toArray(Long[]::new))
                .param("meters", legs.stream().map(Leg::meters).toArray(Long[]::new))
                .update();
    }

    @Override
    public int deleteOlderThan(Instant before) {
        return jdbc.sql("DELETE FROM travel_legs_cache WHERE created_at < :before")
                .param("before", Timestamp.from(before))
                .update();
    }
}
