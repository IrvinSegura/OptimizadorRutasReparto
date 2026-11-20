package com.irvinsegura.routeplanner.analytics.infrastructure.persistence;

import com.irvinsegura.routeplanner.analytics.domain.model.Facts;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.RouteFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.StopFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatCell;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatKind;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopRow;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneArea;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneTotals;
import com.irvinsegura.routeplanner.analytics.domain.port.FactRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFactRepository implements FactRepository {

    private static final String DELIVERED = "s.status IN ('DELIVERED', 'PARTIALLY_DELIVERED')";
    private static final String VISITED = "s.status IN ('DELIVERED', 'PARTIALLY_DELIVERED', 'FAILED')";

    // The stop counts every grouping shares; s is stop_facts and r its route_facts
    private static final String STOP_TOTALS = """
            count(*) AS stops,
            count(*) FILTER (WHERE %2$s) AS visited,
            count(*) FILTER (WHERE %1$s) AS delivered,
            count(*) FILTER (WHERE s.status = 'FAILED') AS failed,
            count(*) FILTER (WHERE s.on_time) AS on_time,
            count(*) FILTER (WHERE s.on_time AND s.in_full) AS otif,
            avg(s.delay_seconds) FILTER (WHERE %1$s) AS avg_delay,
            count(*) FILTER (WHERE %1$s AND r.cost_cents IS NOT NULL) AS delivered_costed,
            count(s.eta_error_seconds) AS eta_measured,
            count(*) FILTER (WHERE abs(s.eta_error_seconds) <= %3$d) AS eta_accurate,
            avg(abs(s.eta_error_seconds)) AS eta_error,
            avg(s.eta_error_seconds) AS eta_bias
            """.formatted(DELIVERED, VISITED, Facts.ETA_ACCURATE_SECONDS);

    private static final String ROUTE_TOTALS = """
            count(*) AS routes,
            count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
            count(DISTINCT vehicle_id) AS vehicles,
            coalesce(sum(planned_meters), 0) AS planned_meters,
            coalesce(sum(planned_meters) FILTER (WHERE actual_meters IS NOT NULL), 0) AS planned_measured,
            coalesce(sum(actual_meters), 0) AS actual_meters,
            count(actual_meters) AS measured_routes,
            coalesce(sum(cost_cents), 0) AS cost_cents,
            avg(utilization)::DOUBLE PRECISION AS utilization,
            coalesce(sum(co2_grams), 0) AS co2_grams,
            count(co2_grams) AS co2_routes
            """;

    private final JdbcClient jdbc;

    JdbcFactRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replace(RouteFact route, List<StopFact> stops, Instant refreshedAt) {
        UUID organizationId = TenantContext.requireOrganizationId();
        jdbc.sql("""
                        INSERT INTO route_facts (route_id, organization_id, service_date, vehicle_id, vehicle_name,
                            driver_id, driver_name, status, stops_total, planned_meters, actual_meters, actual_source,
                            planned_seconds, actual_seconds, cost_cents, currency, utilization, co2_grams,
                            refreshed_at)
                        VALUES (:routeId, :organizationId, :serviceDate, :vehicleId, :vehicleName, :driverId,
                            :driverName, :status, :stopsTotal, :plannedMeters, :actualMeters, :actualSource,
                            :plannedSeconds, :actualSeconds, :costCents, :currency, :utilization, :co2Grams,
                            :refreshedAt)
                        ON CONFLICT (route_id) DO UPDATE SET service_date = excluded.service_date,
                            vehicle_id = excluded.vehicle_id, vehicle_name = excluded.vehicle_name,
                            driver_id = excluded.driver_id, driver_name = excluded.driver_name,
                            status = excluded.status, stops_total = excluded.stops_total,
                            planned_meters = excluded.planned_meters, actual_meters = excluded.actual_meters,
                            actual_source = excluded.actual_source, planned_seconds = excluded.planned_seconds,
                            actual_seconds = excluded.actual_seconds, cost_cents = excluded.cost_cents,
                            currency = excluded.currency, utilization = excluded.utilization,
                            co2_grams = excluded.co2_grams, refreshed_at = excluded.refreshed_at
                        """)
                .param("routeId", route.routeId())
                .param("organizationId", organizationId)
                .param("serviceDate", route.serviceDate())
                .param("vehicleId", route.vehicleId())
                .param("vehicleName", route.vehicleName())
                .param("driverId", route.driverId())
                .param("driverName", route.driverName())
                .param("status", route.status())
                .param("stopsTotal", route.stopsTotal())
                .param("plannedMeters", route.plannedMeters())
                .param("actualMeters", route.actualMeters())
                .param("actualSource", route.actualSource())
                .param("plannedSeconds", route.plannedSeconds())
                .param("actualSeconds", route.actualSeconds())
                .param("costCents", route.costCents())
                .param("currency", route.currency())
                .param("utilization", route.utilization() == null ? null
                        : Math.min(999.0, Math.round(route.utilization() * 1000) / 1000.0))
                .param("co2Grams", route.co2Grams())
                .param("refreshedAt", Timestamp.from(refreshedAt))
                .update();
        // Tracking drops its estimates with the GPS retention; a rebuild after that keeps the ones already taken
        Map<UUID, Instant> keptEtas = new HashMap<>();
        jdbc.sql("SELECT stop_id, first_eta FROM stop_facts WHERE route_id = :routeId AND first_eta IS NOT NULL")
                .param("routeId", route.routeId())
                .query((rs, row) -> keptEtas.put(rs.getObject("stop_id", UUID.class),
                        rs.getTimestamp("first_eta").toInstant()))
                .list();
        jdbc.sql("DELETE FROM stop_facts WHERE route_id = :routeId").param("routeId", route.routeId()).update();
        for (StopFact stop : stops) {
            Instant firstEta = stop.firstEta() != null ? stop.firstEta() : keptEtas.get(stop.stopId());
            Integer etaError = stop.firstEta() != null ? stop.etaErrorSeconds()
                    : Facts.etaError(stop.arrivedAt() != null ? stop.arrivedAt() : stop.completedAt(), firstEta);
            Map<String, Object> params = new HashMap<>();
            params.put("stopId", stop.stopId());
            params.put("organizationId", organizationId);
            params.put("routeId", stop.routeId());
            params.put("serviceDate", stop.serviceDate());
            params.put("driverId", stop.driverId());
            params.put("locationId", stop.locationId());
            params.put("customerCode", stop.customerCode());
            params.put("customerName", stop.customerName());
            params.put("lat", stop.point().latitude());
            params.put("lon", stop.point().longitude());
            params.put("status", stop.status());
            params.put("plannedArrival", Timestamp.from(stop.plannedArrival()));
            params.put("arrivedAt", timestamp(stop.arrivedAt()));
            params.put("completedAt", timestamp(stop.completedAt()));
            params.put("onTime", stop.onTime());
            params.put("inFull", stop.inFull());
            params.put("failureReason", stop.failureReason());
            params.put("delaySeconds", stop.delaySeconds());
            params.put("plannedService", stop.plannedServiceSeconds());
            params.put("actualService", stop.actualServiceSeconds());
            params.put("outsideGeofence", stop.outsideGeofence());
            params.put("firstEta", timestamp(firstEta));
            params.put("etaError", etaError);
            params.put("proofLat", stop.proofPoint() == null ? null : stop.proofPoint().latitude());
            params.put("proofLon", stop.proofPoint() == null ? null : stop.proofPoint().longitude());
            jdbc.sql("""
                            INSERT INTO stop_facts (stop_id, organization_id, route_id, service_date, driver_id,
                                location_id, customer_code, customer_name, point, status, planned_arrival,
                                arrived_at, completed_at, on_time, in_full, failure_reason, delay_seconds,
                                planned_service_seconds, actual_service_seconds, outside_geofence, first_eta,
                                eta_error_seconds, proof_point)
                            VALUES (:stopId, :organizationId, :routeId, :serviceDate, :driverId, :locationId,
                                :customerCode, :customerName, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography,
                                :status, :plannedArrival, :arrivedAt, :completedAt, :onTime, :inFull,
                                :failureReason, :delaySeconds, :plannedService, :actualService, :outsideGeofence,
                                :firstEta, :etaError, CASE WHEN CAST(:proofLat AS DOUBLE PRECISION) IS NULL THEN NULL
                                    ELSE ST_SetSRID(ST_MakePoint(CAST(:proofLon AS DOUBLE PRECISION),
                                        CAST(:proofLat AS DOUBLE PRECISION)), 4326)::geography END)
                            ON CONFLICT (stop_id) DO UPDATE SET route_id = excluded.route_id,
                                service_date = excluded.service_date, driver_id = excluded.driver_id,
                                location_id = excluded.location_id, customer_code = excluded.customer_code,
                                customer_name = excluded.customer_name, point = excluded.point,
                                status = excluded.status, planned_arrival = excluded.planned_arrival,
                                arrived_at = excluded.arrived_at, completed_at = excluded.completed_at,
                                on_time = excluded.on_time, in_full = excluded.in_full,
                                failure_reason = excluded.failure_reason, delay_seconds = excluded.delay_seconds,
                                planned_service_seconds = excluded.planned_service_seconds,
                                actual_service_seconds = excluded.actual_service_seconds,
                                outside_geofence = excluded.outside_geofence, first_eta = excluded.first_eta,
                                eta_error_seconds = excluded.eta_error_seconds,
                                proof_point = excluded.proof_point
                            """)
                    .params(params)
                    .update();
        }
    }

    @Override
    public void deleteRoute(UUID routeId) {
        jdbc.sql("DELETE FROM route_facts WHERE route_id = :routeId").param("routeId", routeId).update();
    }

    @Override
    public Set<UUID> routeIdsBetween(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbc.sql("SELECT route_id FROM route_facts WHERE service_date BETWEEN :from AND :to")
                .param("from", from)
                .param("to", to)
                .query(UUID.class)
                .list());
    }

    @Override
    public StopTotals stopTotals(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + STOP_TOTALS + """
                         FROM stop_facts s JOIN route_facts r ON r.route_id = s.route_id
                        WHERE s.service_date BETWEEN :from AND :to
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> stopTotals(rs))
                .single();
    }

    @Override
    public RouteTotals routeTotals(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + ROUTE_TOTALS + " FROM route_facts WHERE service_date BETWEEN :from AND :to")
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> routeTotals(rs))
                .single();
    }

    @Override
    public List<DayTotals> byDay(LocalDate from, LocalDate to) {
        Map<LocalDate, Long> routes = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT service_date, count(*) AS routes FROM route_facts
                        WHERE service_date BETWEEN :from AND :to GROUP BY service_date ORDER BY service_date
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> routes.put(rs.getObject("service_date", LocalDate.class), rs.getLong("routes")))
                .list();
        Map<LocalDate, StopTotals> stops = new HashMap<>();
        jdbc.sql("SELECT s.service_date, " + STOP_TOTALS + """
                         FROM stop_facts s JOIN route_facts r ON r.route_id = s.route_id
                        WHERE s.service_date BETWEEN :from AND :to GROUP BY s.service_date
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> stops.put(rs.getObject("service_date", LocalDate.class), stopTotals(rs)))
                .list();
        return routes.entrySet().stream()
                .map(day -> new DayTotals(day.getKey(), day.getValue(),
                        stops.getOrDefault(day.getKey(), StopTotals.NONE)))
                .toList();
    }

    @Override
    public List<ReasonCount> failureReasons(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT failure_reason, count(*) AS n FROM stop_facts
                        WHERE service_date BETWEEN :from AND :to AND status = 'FAILED'
                        GROUP BY failure_reason ORDER BY n DESC, failure_reason
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new ReasonCount(rs.getString("failure_reason"), rs.getLong("n")))
                .list();
    }

    @Override
    public List<DriverTotals> byDriver(LocalDate from, LocalDate to) {
        Map<UUID, StopTotals> stops = new HashMap<>();
        jdbc.sql("SELECT s.driver_id, " + STOP_TOTALS + """
                         FROM stop_facts s JOIN route_facts r ON r.route_id = s.route_id
                        WHERE s.service_date BETWEEN :from AND :to GROUP BY s.driver_id
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> stops.put(rs.getObject("driver_id", UUID.class), stopTotals(rs)))
                .list();
        return jdbc.sql("SELECT driver_id, (array_agg(driver_name ORDER BY service_date DESC))[1] AS driver_name, "
                        + ROUTE_TOTALS + """
                         FROM route_facts WHERE service_date BETWEEN :from AND :to GROUP BY driver_id
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> {
                    UUID driverId = rs.getObject("driver_id", UUID.class);
                    return new DriverTotals(driverId, rs.getString("driver_name"), routeTotals(rs),
                            stops.getOrDefault(driverId, StopTotals.NONE));
                })
                .list()
                .stream()
                .sorted((a, b) -> Long.compare(b.stops().visited(), a.stops().visited()))
                .toList();
    }

    @Override
    public List<ZoneTotals> byZone(LocalDate from, LocalDate to, List<ZoneArea> zones) {
        // The zones travel as text and are read once; each stop takes the first that covers it
        return jdbc.sql("""
                        WITH zones AS MATERIALIZED (
                            SELECT z.id, z.ord, ST_GeogFromText(z.area) AS area
                            FROM unnest(CAST(:ids AS uuid[]), CAST(:areas AS text[])) WITH ORDINALITY AS z(id, area, ord)
                        )
                        SELECT zone.id AS zone_id, count(DISTINCT s.route_id) AS routes, """ + STOP_TOTALS + """
                         FROM stop_facts s JOIN route_facts r ON r.route_id = s.route_id
                        LEFT JOIN LATERAL (
                            SELECT zones.id FROM zones WHERE ST_Covers(zones.area, s.point) ORDER BY zones.ord LIMIT 1
                        ) zone ON true
                        WHERE s.service_date BETWEEN :from AND :to
                        GROUP BY zone.id
                        """)
                .param("ids", zones.stream().map(ZoneArea::id).toArray(UUID[]::new))
                .param("areas", zones.stream().map(zone -> wkt(zone.area())).toArray(String[]::new))
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new ZoneTotals(rs.getObject("zone_id", UUID.class), rs.getLong("routes"),
                        stopTotals(rs)))
                .list();
    }

    /** A closed ring in longitude-latitude order, as WKT wants it. */
    private static String wkt(List<GeoPoint> area) {
        List<GeoPoint> ring = new ArrayList<>(area);
        ring.add(area.getFirst());
        return "SRID=4326;POLYGON((" + ring.stream()
                .map(point -> String.format(Locale.ROOT, "%.7f %.7f", point.longitude(), point.latitude()))
                .collect(Collectors.joining(", ")) + "))";
    }

    @Override
    public List<CustomerTotals> byCustomer(LocalDate from, LocalDate to, int limit) {
        return jdbc.sql("""
                        SELECT s.location_id,
                            (array_agg(s.customer_code ORDER BY s.service_date DESC))[1] AS customer_code,
                            (array_agg(s.customer_name ORDER BY s.service_date DESC))[1] AS customer_name,
                            count(*) FILTER (WHERE %2$s) AS visited,
                            count(*) FILTER (WHERE %1$s) AS delivered,
                            count(*) FILTER (WHERE s.status = 'FAILED') AS failed,
                            count(*) FILTER (WHERE %1$s AND s.on_time = false) AS late,
                            avg(s.delay_seconds) FILTER (WHERE %1$s) AS avg_delay,
                            avg(s.actual_service_seconds) AS avg_service,
                            (array_agg(s.planned_service_seconds ORDER BY s.service_date DESC))[1] AS planned_service,
                            mode() WITHIN GROUP (ORDER BY s.failure_reason)
                                FILTER (WHERE s.status = 'FAILED') AS top_reason,
                            max(s.service_date) FILTER (WHERE %2$s) AS last_visit
                        FROM stop_facts s
                        WHERE s.service_date BETWEEN :from AND :to
                        GROUP BY s.location_id
                        HAVING count(*) FILTER (WHERE %2$s) > 0
                        ORDER BY count(*) FILTER (WHERE s.status = 'FAILED' OR (%1$s AND s.on_time = false)) DESC,
                            count(*) FILTER (WHERE %2$s) DESC, customer_name
                        LIMIT :limit
                        """.formatted(DELIVERED, VISITED))
                .param("from", from)
                .param("to", to)
                .param("limit", limit)
                .query((rs, row) -> new CustomerTotals(rs.getObject("location_id", UUID.class),
                        rs.getString("customer_code"), rs.getString("customer_name"), rs.getLong("visited"),
                        rs.getLong("delivered"), rs.getLong("failed"), rs.getLong("late"),
                        nullableDouble(rs, "avg_delay"), nullableDouble(rs, "avg_service"),
                        rs.getInt("planned_service"), rs.getString("top_reason"),
                        rs.getObject("last_visit", LocalDate.class)))
                .list();
    }

    @Override
    public List<HeatCell> heat(LocalDate from, LocalDate to, HeatKind kind, int limit) {
        String which = switch (kind) {
            case DELIVERIES -> DELIVERED;
            case FAILURES -> "s.status = 'FAILED'";
            case LATE -> DELIVERED + " AND s.on_time = false";
        };
        // Three decimals of a degree is about 110 m north to south, a block or two
        return jdbc.sql("""
                        SELECT round(ST_Y(s.point::geometry)::NUMERIC, 3)::DOUBLE PRECISION AS lat,
                            round(ST_X(s.point::geometry)::NUMERIC, 3)::DOUBLE PRECISION AS lon,
                            count(*) AS n
                        FROM stop_facts s
                        WHERE s.service_date BETWEEN :from AND :to AND %s
                        GROUP BY 1, 2 ORDER BY n DESC LIMIT :limit
                        """.formatted(which))
                .param("from", from)
                .param("to", to)
                .param("limit", limit)
                .query((rs, row) -> new HeatCell(rs.getDouble("lat"), rs.getDouble("lon"), rs.getLong("n")))
                .list();
    }

    @Override
    public List<StopRow> stopRows(LocalDate from, LocalDate to, int limit) {
        return jdbc.sql("""
                        SELECT s.service_date, r.driver_name, r.vehicle_name, s.customer_code, s.customer_name,
                            s.status, s.planned_arrival, s.arrived_at, s.completed_at, s.on_time, s.in_full,
                            s.delay_seconds, s.failure_reason, s.actual_service_seconds, s.first_eta,
                            s.eta_error_seconds
                        FROM stop_facts s JOIN route_facts r ON r.route_id = s.route_id
                        WHERE s.service_date BETWEEN :from AND :to
                        ORDER BY s.service_date, r.driver_name, s.planned_arrival
                        LIMIT :limit
                        """)
                .param("from", from)
                .param("to", to)
                .param("limit", limit)
                .query((rs, row) -> new StopRow(rs.getObject("service_date", LocalDate.class),
                        rs.getString("driver_name"), rs.getString("vehicle_name"), rs.getString("customer_code"),
                        rs.getString("customer_name"), rs.getString("status"), instant(rs, "planned_arrival"),
                        instant(rs, "arrived_at"), instant(rs, "completed_at"), rs.getObject("on_time", Boolean.class),
                        rs.getObject("in_full", Boolean.class), rs.getObject("delay_seconds", Integer.class),
                        rs.getString("failure_reason"), rs.getObject("actual_service_seconds", Integer.class),
                        instant(rs, "first_eta"), rs.getObject("eta_error_seconds", Integer.class)))
                .list();
    }

    @Override
    public Map<UUID, UUID> driversOfRoutes(LocalDate from, LocalDate to) {
        Map<UUID, UUID> drivers = new HashMap<>();
        jdbc.sql("SELECT route_id, driver_id FROM route_facts WHERE service_date BETWEEN :from AND :to")
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> drivers.put(rs.getObject("route_id", UUID.class),
                        rs.getObject("driver_id", UUID.class)))
                .list();
        return drivers;
    }

    private static StopTotals stopTotals(ResultSet rs) throws SQLException {
        return new StopTotals(rs.getLong("stops"), rs.getLong("visited"), rs.getLong("delivered"),
                rs.getLong("failed"), rs.getLong("on_time"), rs.getLong("otif"), nullableDouble(rs, "avg_delay"),
                rs.getLong("delivered_costed"), rs.getLong("eta_measured"), rs.getLong("eta_accurate"),
                nullableDouble(rs, "eta_error"), nullableDouble(rs, "eta_bias"));
    }

    private static RouteTotals routeTotals(ResultSet rs) throws SQLException {
        return new RouteTotals(rs.getLong("routes"), rs.getLong("completed"), rs.getLong("vehicles"),
                rs.getLong("planned_meters"), rs.getLong("planned_measured"), rs.getLong("actual_meters"),
                rs.getLong("measured_routes"), rs.getLong("cost_cents"), nullableDouble(rs, "utilization"),
                rs.getLong("co2_grams"), rs.getLong("co2_routes"));
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    @Override
    public void lockRoute(UUID routeId) {
        // A transaction-scoped advisory lock: released on commit or rollback, nothing to clean up
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", routeId.getMostSignificantBits() ^ routeId.getLeastSignificantBits())
                .query((rs, row) -> 0)
                .list();
    }
}
