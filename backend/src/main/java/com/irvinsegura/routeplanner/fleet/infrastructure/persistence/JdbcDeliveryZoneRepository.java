package com.irvinsegura.routeplanner.fleet.infrastructure.persistence;

import com.irvinsegura.routeplanner.fleet.domain.model.DeliveryZone;
import com.irvinsegura.routeplanner.fleet.domain.port.DeliveryZoneRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDeliveryZoneRepository implements DeliveryZoneRepository {

    private static final String COLUMNS = "z.id, z.name, z.color, ST_AsText(z.area::geometry) AS area";

    private final JdbcClient jdbc;

    JdbcDeliveryZoneRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(DeliveryZone zone) {
        jdbc.sql("""
                        INSERT INTO delivery_zones (id, organization_id, name, color, area, created_at, updated_at)
                        VALUES (:id, :organizationId, :name, :color, ST_GeogFromText(:area), now(), now())
                        """)
                .param("id", zone.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("name", zone.name())
                .param("color", zone.color())
                .param("area", Polygons.wkt(zone.area()))
                .update();
    }

    @Override
    public void update(DeliveryZone zone) {
        jdbc.sql("""
                        UPDATE delivery_zones SET name = :name, color = :color, area = ST_GeogFromText(:area),
                            updated_at = now()
                        WHERE id = :id AND archived_at IS NULL
                        """)
                .param("id", zone.id())
                .param("name", zone.name())
                .param("color", zone.color())
                .param("area", Polygons.wkt(zone.area()))
                .update();
    }

    @Override
    public Optional<DeliveryZone> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM delivery_zones z WHERE z.id = :id AND z.archived_at IS NULL")
                .param("id", id)
                .query(JdbcDeliveryZoneRepository::map)
                .optional();
    }

    @Override
    public List<DeliveryZone> all() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM delivery_zones z WHERE z.archived_at IS NULL ORDER BY z.name, z.id")
                .query(JdbcDeliveryZoneRepository::map)
                .list();
    }

    @Override
    public int countEver() {
        return jdbc.sql("SELECT count(*) FROM delivery_zones").query(Integer.class).single();
    }

    @Override
    public void archive(UUID id, Instant at) {
        jdbc.sql("UPDATE delivery_zones SET archived_at = :at WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    private static DeliveryZone map(ResultSet rs, int row) throws SQLException {
        return new DeliveryZone(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("color"),
                Polygons.parse(rs.getString("area")));
    }
}
