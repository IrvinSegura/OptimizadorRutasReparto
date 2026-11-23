package com.irvinsegura.routeplanner.fleet.infrastructure.persistence;

import com.irvinsegura.routeplanner.fleet.domain.model.RestrictedZone;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.port.ZoneRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcZoneRepository implements ZoneRepository {

    private static final String COLUMNS = """
            z.id, z.name, ST_AsText(z.area::geometry) AS area, z.blocked_vehicle_types, z.restricted_from,
            z.restricted_to""";

    private final JdbcClient jdbc;

    JdbcZoneRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(RestrictedZone zone) {
        jdbc.sql("""
                        INSERT INTO restricted_zones (id, organization_id, name, area, blocked_vehicle_types,
                            restricted_from, restricted_to, created_at, updated_at)
                        VALUES (:id, :organizationId, :name, ST_GeogFromText(:area), :types,
                            CAST(:from AS time), CAST(:to AS time), now(), now())
                        """)
                .params(parameters(zone))
                .param("organizationId", TenantContext.requireOrganizationId())
                .update();
    }

    @Override
    public void update(RestrictedZone zone) {
        jdbc.sql("""
                        UPDATE restricted_zones
                        SET name = :name, area = ST_GeogFromText(:area), blocked_vehicle_types = :types,
                            restricted_from = CAST(:from AS time), restricted_to = CAST(:to AS time),
                            updated_at = now()
                        WHERE id = :id AND archived_at IS NULL
                        """)
                .params(parameters(zone))
                .update();
    }

    @Override
    public Optional<RestrictedZone> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM restricted_zones z WHERE z.id = :id AND z.archived_at IS NULL")
                .param("id", id)
                .query(JdbcZoneRepository::map)
                .optional();
    }

    @Override
    public List<RestrictedZone> all() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM restricted_zones z WHERE z.archived_at IS NULL ORDER BY z.name, z.id")
                .query(JdbcZoneRepository::map)
                .list();
    }

    @Override
    public void archive(UUID id, Instant at) {
        jdbc.sql("UPDATE restricted_zones SET archived_at = :at WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public boolean isSimpleShape(List<GeoPoint> area) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT ST_IsValid(ST_GeomFromText(:area, 4326))")
                .param("area", Polygons.wkt(area).substring("SRID=4326;".length()))
                .query(Boolean.class)
                .single());
    }

    @Override
    public Map<GeoPoint, List<RestrictedZone>> containing(Collection<GeoPoint> points) {
        List<GeoPoint> distinct = points.stream().distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        Map<GeoPoint, List<RestrictedZone>> found = new LinkedHashMap<>();
        jdbc.sql("SELECT p.idx, " + COLUMNS + """
                         FROM unnest(:latitudes::float8[], :longitudes::float8[]) WITH ORDINALITY AS p(lat, lng, idx)
                        JOIN restricted_zones z ON z.archived_at IS NULL
                            AND ST_Covers(z.area, ST_SetSRID(ST_MakePoint(p.lng, p.lat), 4326)::geography)
                        ORDER BY p.idx, z.name
                        """)
                .param("latitudes", distinct.stream().map(GeoPoint::latitude).toArray(Double[]::new))
                .param("longitudes", distinct.stream().map(GeoPoint::longitude).toArray(Double[]::new))
                .query(rs -> {
                    GeoPoint point = distinct.get(rs.getInt("idx") - 1);
                    found.computeIfAbsent(point, key -> new ArrayList<>()).add(map(rs, 0));
                });
        return found;
    }

    private static Map<String, Object> parameters(RestrictedZone zone) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("id", zone.id());
        params.put("name", zone.name());
        params.put("area", Polygons.wkt(zone.area()));
        params.put("types", zone.blockedTypes().stream().map(Enum::name).sorted().toArray(String[]::new));
        params.put("from", zone.restrictedFrom() == null ? null : zone.restrictedFrom().toString());
        params.put("to", zone.restrictedTo() == null ? null : zone.restrictedTo().toString());
        return params;
    }

    private static RestrictedZone map(ResultSet rs, int row) throws SQLException {
        Time from = rs.getTime("restricted_from");
        Time to = rs.getTime("restricted_to");
        return new RestrictedZone(rs.getObject("id", UUID.class), rs.getString("name"),
                Polygons.parse(rs.getString("area")),
                Arrays.stream((String[]) rs.getArray("blocked_vehicle_types").getArray())
                        .map(VehicleType::valueOf)
                        .collect(Collectors.toSet()),
                from == null ? null : from.toLocalTime(), to == null ? null : to.toLocalTime());
    }
}
