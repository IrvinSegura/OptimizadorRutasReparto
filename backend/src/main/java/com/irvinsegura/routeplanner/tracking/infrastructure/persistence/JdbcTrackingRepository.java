package com.irvinsegura.routeplanner.tracking.infrastructure.persistence;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Ping;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.StopEta;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTrackingRepository implements TrackingRepository {

    private static final String POSITION_COLUMNS = """
            route_id, service_date, recorded_at, ST_Y(point::geometry) AS lat, ST_X(point::geometry) AS lon,
            accuracy_m, speed_mps, heading, battery_pct""";

    // Points simplified to about 5 m: enough to draw the path, a fraction of the rows. A truck that never moved keeps
    // its point instead of collapsing to nothing
    private static final double TRACE_TOLERANCE_DEGREES = 0.00005;

    private final JdbcClient jdbc;

    JdbcTrackingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(UUID routeId, LocalDate serviceDate, List<Ping> pings, Instant receivedAt) {
        if (pings.isEmpty()) {
            return;
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        StringBuilder sql = new StringBuilder("""
                INSERT INTO location_pings (organization_id, route_id, recorded_at, received_at, point, accuracy_m,
                    speed_mps, heading, battery_pct) VALUES
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("organizationId", organizationId);
        params.put("routeId", routeId);
        params.put("receivedAt", Timestamp.from(receivedAt));
        for (int i = 0; i < pings.size(); i++) {
            Ping ping = pings.get(i);
            if (i > 0) {
                sql.append(", ");
            }
            sql.append("""
                    (:organizationId, :routeId, :recordedAt%1$d, :receivedAt,
                     ST_SetSRID(ST_MakePoint(:lon%1$d, :lat%1$d), 4326)::geography, :accuracy%1$d, :speed%1$d,
                     :heading%1$d, :battery%1$d)""".formatted(i));
            params.put("recordedAt" + i, Timestamp.from(ping.recordedAt()));
            params.put("lat" + i, ping.point().latitude());
            params.put("lon" + i, ping.point().longitude());
            params.put("accuracy" + i, ping.accuracyMeters());
            params.put("speed" + i, ping.speedMps());
            params.put("heading" + i, ping.heading());
            params.put("battery" + i, ping.batteryPercent());
        }
        jdbc.sql(sql.toString()).params(params).update();

        Ping newest = pings.stream().max(Comparator.comparing(Ping::recordedAt)).orElseThrow();
        Map<String, Object> last = new HashMap<>();
        last.put("routeId", routeId);
        last.put("organizationId", organizationId);
        last.put("serviceDate", serviceDate);
        last.put("recordedAt", Timestamp.from(newest.recordedAt()));
        last.put("lat", newest.point().latitude());
        last.put("lon", newest.point().longitude());
        last.put("accuracy", newest.accuracyMeters());
        last.put("speed", newest.speedMps());
        last.put("heading", newest.heading());
        last.put("battery", newest.batteryPercent());
        jdbc.sql("""
                        INSERT INTO vehicle_last_positions (route_id, organization_id, service_date, recorded_at, point,
                            accuracy_m, speed_mps, heading, battery_pct)
                        VALUES (:routeId, :organizationId, :serviceDate, :recordedAt,
                            ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :accuracy, :speed, :heading,
                            :battery)
                        ON CONFLICT (route_id) DO UPDATE SET recorded_at = excluded.recorded_at,
                            point = excluded.point, accuracy_m = excluded.accuracy_m, speed_mps = excluded.speed_mps,
                            heading = excluded.heading, battery_pct = excluded.battery_pct
                        WHERE vehicle_last_positions.recorded_at < excluded.recorded_at
                        """)
                .params(last)
                .update();
    }

    @Override
    public Optional<LastPosition> lastPosition(UUID routeId) {
        return jdbc.sql("SELECT " + POSITION_COLUMNS + " FROM vehicle_last_positions WHERE route_id = :routeId")
                .param("routeId", routeId)
                .query(JdbcTrackingRepository::mapPosition)
                .optional();
    }

    @Override
    public List<LastPosition> lastPositionsOn(LocalDate date) {
        return jdbc.sql("SELECT " + POSITION_COLUMNS + " FROM vehicle_last_positions WHERE service_date = :date")
                .param("date", date)
                .query(JdbcTrackingRepository::mapPosition)
                .list();
    }

    @Override
    public List<Ping> pingsSince(UUID routeId, Instant after) {
        return jdbc.sql("""
                        SELECT recorded_at, ST_Y(point::geometry) AS lat, ST_X(point::geometry) AS lon, accuracy_m,
                            speed_mps, heading, battery_pct
                        FROM location_pings
                        WHERE route_id = :routeId AND recorded_at > :after
                        ORDER BY recorded_at
                        """)
                .param("routeId", routeId)
                .param("after", Timestamp.from(after))
                .query(JdbcTrackingRepository::mapPing)
                .list();
    }

    @Override
    public List<GeoPoint> trace(UUID routeId) {
        return jdbc.sql("""
                        WITH line AS (
                            SELECT ST_Simplify(ST_MakeLine(point::geometry ORDER BY recorded_at), :tolerance, true)
                                AS geom
                            FROM location_pings WHERE route_id = :routeId
                        )
                        SELECT ST_Y(dump.geom) AS lat, ST_X(dump.geom) AS lon
                        FROM line, ST_DumpPoints(line.geom) AS dump
                        WHERE line.geom IS NOT NULL
                        ORDER BY dump.path
                        """)
                .param("routeId", routeId)
                .param("tolerance", TRACE_TOLERANCE_DEGREES)
                .query((rs, row) -> new GeoPoint(rs.getDouble("lat"), rs.getDouble("lon")))
                .list();
    }

    @Override
    public Long drivenMeters(UUID routeId) {
        return jdbc.sql("""
                        SELECT round(ST_Length(ST_Simplify(ST_MakeLine(point::geometry ORDER BY recorded_at),
                            :tolerance, true)::geography))::BIGINT AS meters
                        FROM location_pings WHERE route_id = :routeId
                        HAVING count(*) >= 2
                        """)
                .param("routeId", routeId)
                .param("tolerance", TRACE_TOLERANCE_DEGREES)
                .query((rs, row) -> rs.getObject("meters", Long.class))
                .optional()
                .orElse(null);
    }

    @Override
    public void replaceEtas(UUID routeId, List<StopEta> etas, Instant computedAt, String source) {
        jdbc.sql("DELETE FROM stop_etas WHERE route_id = :routeId").param("routeId", routeId).update();
        UUID organizationId = TenantContext.requireOrganizationId();
        for (StopEta eta : etas) {
            jdbc.sql("""
                            INSERT INTO stop_etas (stop_id, organization_id, route_id, eta, computed_at, source)
                            VALUES (:stopId, :organizationId, :routeId, :eta, :computedAt, :source)
                            ON CONFLICT (stop_id) DO UPDATE SET route_id = excluded.route_id, eta = excluded.eta,
                                computed_at = excluded.computed_at, source = excluded.source
                            """)
                    .param("stopId", eta.stopId())
                    .param("organizationId", organizationId)
                    .param("routeId", routeId)
                    .param("eta", Timestamp.from(eta.eta()))
                    .param("computedAt", Timestamp.from(computedAt))
                    .param("source", source)
                    .update();
        }
    }

    @Override
    public List<StoredEta> etas(UUID routeId) {
        return jdbc.sql("SELECT stop_id, eta, computed_at, source FROM stop_etas WHERE route_id = :routeId")
                .param("routeId", routeId)
                .query((rs, row) -> new StoredEta(rs.getObject("stop_id", UUID.class),
                        rs.getTimestamp("eta").toInstant(), rs.getTimestamp("computed_at").toInstant(),
                        rs.getString("source")))
                .list();
    }

    @Override
    public void recordFirstEtas(UUID routeId, List<StopEta> etas, Instant computedAt, String source) {
        UUID organizationId = TenantContext.requireOrganizationId();
        for (StopEta eta : etas) {
            jdbc.sql("""
                            INSERT INTO first_etas (stop_id, organization_id, route_id, eta, computed_at, source)
                            VALUES (:stopId, :organizationId, :routeId, :eta, :computedAt, :source)
                            ON CONFLICT (stop_id) DO NOTHING
                            """)
                    .param("stopId", eta.stopId())
                    .param("organizationId", organizationId)
                    .param("routeId", routeId)
                    .param("eta", Timestamp.from(eta.eta()))
                    .param("computedAt", Timestamp.from(computedAt))
                    .param("source", source)
                    .update();
        }
    }

    @Override
    public List<StoredEta> firstEtas(Collection<UUID> stopIds) {
        if (stopIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT stop_id, eta, computed_at, source FROM first_etas WHERE stop_id IN (:stopIds)")
                .param("stopIds", stopIds)
                .query((rs, row) -> new StoredEta(rs.getObject("stop_id", UUID.class),
                        rs.getTimestamp("eta").toInstant(), rs.getTimestamp("computed_at").toInstant(),
                        rs.getString("source")))
                .list();
    }

    @Override
    public void ensurePartition(LocalDate month) {
        jdbc.sql("SELECT create_location_pings_partition(:month)").param("month", month).query().singleRow();
    }

    @Override
    public int dropPartitionsBefore(LocalDate day) {
        return jdbc.sql("SELECT drop_location_pings_partitions_before(:day)")
                .param("day", day)
                .query(Integer.class)
                .single();
    }

    private static LastPosition mapPosition(ResultSet rs, int row) throws SQLException {
        return new LastPosition(rs.getObject("route_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                mapPing(rs, row));
    }

    private static Ping mapPing(ResultSet rs, int row) throws SQLException {
        return new Ping(rs.getTimestamp("recorded_at").toInstant(), new GeoPoint(rs.getDouble("lat"),
                rs.getDouble("lon")), nullableDouble(rs, "accuracy_m"), nullableDouble(rs, "speed_mps"),
                nullableDouble(rs, "heading"), rs.getObject("battery_pct", Integer.class));
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    @Override
    public int deleteBefore(Instant cutoff) {
        Timestamp before = Timestamp.from(cutoff);
        jdbc.sql("DELETE FROM vehicle_last_positions WHERE recorded_at < :before").param("before", before).update();
        jdbc.sql("DELETE FROM stop_etas WHERE computed_at < :before").param("before", before).update();
        jdbc.sql("DELETE FROM first_etas WHERE computed_at < :before").param("before", before).update();
        return jdbc.sql("DELETE FROM location_pings WHERE recorded_at < :before").param("before", before).update();
    }
}
