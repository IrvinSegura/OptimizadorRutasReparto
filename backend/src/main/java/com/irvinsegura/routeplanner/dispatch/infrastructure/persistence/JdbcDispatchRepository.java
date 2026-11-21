package com.irvinsegura.routeplanner.dispatch.infrastructure.persistence;

import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.instant;
import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.timestamp;

import com.irvinsegura.routeplanner.dispatch.domain.model.CheckItem;
import com.irvinsegura.routeplanner.dispatch.domain.model.FailureReason;
import com.irvinsegura.routeplanner.dispatch.domain.model.OrderOutcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopSnapshot;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.VehicleCheck;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcDispatchRepository implements DispatchRepository {

    private static final String ROUTE_COLUMNS = """
            id, scenario_id, service_date, vehicle_id, vehicle_name, plate, driver_id, driver_name, depot_id,
            depot_name, ST_Y(depot_point::geometry) AS depot_lat, ST_X(depot_point::geometry) AS depot_lon,
            return_depot_id, return_depot_name, ST_Y(return_depot_point::geometry) AS return_depot_lat,
            ST_X(return_depot_point::geometry) AS return_depot_lon, status,
            planned_start, planned_end, planned_distance_m, started_at, completed_at, odometer_start_km,
            odometer_end_km, cash_counted_cents, cash_closed_at, cash_notes, currency, version""";

    private static final String STOP_COLUMNS = """
            id, route_id, sequence, location_id, customer_name, ST_Y(point::geometry) AS lat,
            ST_X(point::geometry) AS lon, snapshot, service_seconds, amount_due_cents, planned_arrival,
            planned_departure, status, arrived_at, completed_at, failure_reason, failure_notes, cancelled_reason,
            version""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcDispatchRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean insertRoute(Route route, List<Stop> stops) {
        UUID organizationId = TenantContext.requireOrganizationId();
        int inserted = jdbc.sql("""
                        INSERT INTO routes (id, organization_id, scenario_id, service_date, vehicle_id, vehicle_name,
                            plate, driver_id, driver_name, depot_id, depot_name, depot_point, return_depot_id,
                            return_depot_name, return_depot_point, status, planned_start,
                            planned_end, planned_distance_m, currency, version, created_at, updated_at)
                        VALUES (:id, :organizationId, :scenarioId, :serviceDate, :vehicleId, :vehicleName, :plate,
                            :driverId, :driverName, :depotId, :depotName,
                            ST_SetSRID(ST_MakePoint(:depotLon, :depotLat), 4326)::geography, :returnDepotId,
                            :returnDepotName, ST_SetSRID(ST_MakePoint(CAST(:returnDepotLon AS DOUBLE PRECISION),
                                CAST(:returnDepotLat AS DOUBLE PRECISION)), 4326)::geography,
                            :status, :plannedStart,
                            :plannedEnd, :plannedDistance, :currency, 0, now(), now())
                        ON CONFLICT (organization_id, scenario_id, vehicle_id) DO NOTHING
                        """)
                .param("id", route.id())
                .param("organizationId", organizationId)
                .param("scenarioId", route.scenarioId())
                .param("serviceDate", route.serviceDate())
                .param("vehicleId", route.vehicleId())
                .param("vehicleName", route.vehicleName())
                .param("plate", route.plate())
                .param("driverId", route.driverId())
                .param("driverName", route.driverName())
                .param("depotId", route.depotId())
                .param("depotName", route.depotName())
                .param("depotLat", route.depot().latitude())
                .param("depotLon", route.depot().longitude())
                .param("returnDepotId", route.returnDepotId())
                .param("returnDepotName", route.returnDepotName())
                .param("returnDepotLat", route.returnDepot() == null ? null : route.returnDepot().latitude())
                .param("returnDepotLon", route.returnDepot() == null ? null : route.returnDepot().longitude())
                .param("status", route.status().name())
                .param("plannedStart", Timestamp.from(route.plannedStart()))
                .param("plannedEnd", Timestamp.from(route.plannedEnd()))
                .param("plannedDistance", route.plannedDistanceMeters())
                .param("currency", route.currency())
                .update();
        if (inserted == 0) {
            return false;
        }
        for (Stop stop : stops) {
            insertStopRow(organizationId, route.id(), stop);
        }
        return true;
    }

    @Override
    public void insertStop(Stop stop) {
        jdbc.sql("""
                        UPDATE stops SET sequence = sequence + 1, version = version + 1, updated_at = now()
                        WHERE route_id = :routeId AND sequence >= :sequence
                        """)
                .param("routeId", stop.routeId())
                .param("sequence", stop.sequence())
                .update();
        insertStopRow(TenantContext.requireOrganizationId(), stop.routeId(), stop);
    }

    @Override
    public void resequenceStops(UUID routeId, Map<UUID, Integer> sequences) {
        if (sequences.isEmpty()) {
            return;
        }
        List<UUID> ids = new ArrayList<>(sequences.keySet());
        jdbc.sql("""
                        UPDATE stops s SET sequence = n.sequence, version = s.version + 1, updated_at = now()
                        FROM unnest(:ids::uuid[], :sequences::int[]) AS n(id, sequence)
                        WHERE s.id = n.id AND s.route_id = :routeId
                        """)
                .param("routeId", routeId)
                .param("ids", ids.toArray(UUID[]::new))
                .param("sequences", ids.stream().map(sequences::get).toArray(Integer[]::new))
                .update();
    }

    @Override
    public void replanStop(UUID stopId, Instant plannedArrival, Instant plannedDeparture) {
        jdbc.sql("""
                        UPDATE stops SET planned_arrival = :arrival, planned_departure = :departure,
                            version = version + 1, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", stopId)
                .param("arrival", Timestamp.from(plannedArrival))
                .param("departure", Timestamp.from(plannedDeparture))
                .update();
    }

    private void insertStopRow(UUID organizationId, UUID routeId, Stop stop) {
        jdbc.sql("""
                        INSERT INTO stops (id, organization_id, route_id, sequence, location_id, customer_name,
                            point, snapshot, service_seconds, amount_due_cents, planned_arrival,
                            planned_departure, status, version, updated_at)
                        VALUES (:id, :organizationId, :routeId, :sequence, :locationId, :customerName,
                            ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, CAST(:snapshot AS jsonb),
                            :serviceSeconds, :amountDue, :plannedArrival, :plannedDeparture, :status, 0, now())
                        """)
                .param("id", stop.id())
                .param("organizationId", organizationId)
                .param("routeId", routeId)
                .param("sequence", stop.sequence())
                .param("locationId", stop.locationId())
                .param("customerName", stop.customerName())
                .param("lat", stop.point().latitude())
                .param("lon", stop.point().longitude())
                .param("snapshot", json.writeValueAsString(stop.snapshot()))
                .param("serviceSeconds", stop.serviceSeconds())
                .param("amountDue", stop.amountDueCents())
                .param("plannedArrival", Timestamp.from(stop.plannedArrival()))
                .param("plannedDeparture", Timestamp.from(stop.plannedDeparture()))
                .param("status", stop.status().name())
                .update();
        for (StopOrder order : stop.orders()) {
            jdbc.sql("""
                            INSERT INTO stop_orders (organization_id, stop_id, order_id, order_ref)
                            VALUES (:organizationId, :stopId, :orderId, :orderRef)
                            """)
                    .param("organizationId", organizationId)
                    .param("stopId", stop.id())
                    .param("orderId", order.orderId())
                    .param("orderRef", order.orderRef())
                    .update();
        }
    }

    @Override
    public boolean updateRoute(Route route) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", route.id());
        params.put("version", route.version());
        params.put("status", route.status().name());
        params.put("startedAt", timestamp(route.startedAt()));
        params.put("completedAt", timestamp(route.completedAt()));
        params.put("odometerStart", route.odometerStartKm());
        params.put("odometerEnd", route.odometerEndKm());
        params.put("cashCounted", route.cashCountedCents());
        params.put("cashClosedAt", timestamp(route.cashClosedAt()));
        params.put("cashNotes", route.cashNotes());
        return jdbc.sql("""
                        UPDATE routes SET status = :status, started_at = :startedAt, completed_at = :completedAt,
                            odometer_start_km = :odometerStart, odometer_end_km = :odometerEnd,
                            cash_counted_cents = :cashCounted, cash_closed_at = :cashClosedAt,
                            cash_notes = :cashNotes, version = version + 1, updated_at = now()
                        WHERE id = :id AND version = :version
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public void touchRoute(UUID routeId) {
        jdbc.sql("UPDATE routes SET version = version + 1, updated_at = now() WHERE id = :id")
                .param("id", routeId)
                .update();
    }

    @Override
    public Optional<Route> findRoute(UUID id) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + " FROM routes WHERE id = :id")
                .param("id", id)
                .query(JdbcDispatchRepository::mapRoute)
                .optional();
    }

    @Override
    public Optional<Route> findRouteForUpdate(UUID id) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + " FROM routes WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(JdbcDispatchRepository::mapRoute)
                .optional();
    }

    @Override
    public List<Route> routesOn(LocalDate date) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + " FROM routes WHERE service_date = :date ORDER BY vehicle_name, id")
                .param("date", date)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public List<UUID> routeIdsBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT id FROM routes WHERE service_date BETWEEN :from AND :to ORDER BY service_date, id")
                .param("from", from)
                .param("to", to)
                .query(UUID.class)
                .list();
    }

    @Override
    public List<Route> unfinishedRoutesBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + """
                         FROM routes
                        WHERE service_date BETWEEN :from AND :to AND status <> 'COMPLETED'
                        ORDER BY service_date, vehicle_name, id
                        """)
                .param("from", from)
                .param("to", to)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public List<Route> routesOfDriver(UUID driverId, LocalDate date) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + """
                         FROM routes WHERE driver_id = :driverId AND service_date = :date
                        ORDER BY planned_start, id
                        """)
                .param("driverId", driverId)
                .param("date", date)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public List<Route> routesOfScenario(UUID scenarioId) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + " FROM routes WHERE scenario_id = :scenarioId")
                .param("scenarioId", scenarioId)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public List<Route> routesOfScenarioForUpdate(UUID scenarioId) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + " FROM routes WHERE scenario_id = :scenarioId ORDER BY id FOR UPDATE")
                .param("scenarioId", scenarioId)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public int deleteUnstartedRoutesCreatedBefore(UUID scenarioId, Instant before) {
        return jdbc.sql("""
                        DELETE FROM routes WHERE scenario_id = :scenarioId AND status = 'ASSIGNED'
                            AND created_at < :before
                        """)
                .param("scenarioId", scenarioId)
                .param("before", Timestamp.from(before))
                .update();
    }

    @Override
    public int deleteUnstartedRoutesOf(UUID scenarioId) {
        return jdbc.sql("DELETE FROM routes WHERE scenario_id = :scenarioId AND status = 'ASSIGNED'")
                .param("scenarioId", scenarioId)
                .update();
    }

    @Override
    public boolean appendStopNote(UUID stopId, String note) {
        // The version moves so phones that cached the stop take the new note on their next download
        return jdbc.sql("""
                        UPDATE stops
                        SET snapshot = jsonb_set(snapshot, '{notes}',
                                COALESCE(snapshot -> 'notes', '[]'::jsonb) || to_jsonb(CAST(:note AS text))),
                            version = version + 1, updated_at = now()
                        WHERE id = :id AND status IN ('PENDING', 'ARRIVED', 'SKIPPED')
                        """)
                .param("id", stopId)
                .param("note", note)
                .update() == 1;
    }

    @Override
    public boolean updateStop(Stop stop) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", stop.id());
        params.put("version", stop.version());
        params.put("routeId", stop.routeId());
        params.put("sequence", stop.sequence());
        params.put("status", stop.status().name());
        params.put("arrivedAt", timestamp(stop.arrivedAt()));
        params.put("completedAt", timestamp(stop.completedAt()));
        params.put("failureReason", stop.failureReason() == null ? null : stop.failureReason().name());
        params.put("failureNotes", stop.failureNotes());
        params.put("cancelledReason", stop.cancelledReason());
        boolean updated = jdbc.sql("""
                        UPDATE stops SET route_id = :routeId, sequence = :sequence, status = :status,
                            arrived_at = :arrivedAt, completed_at = :completedAt, failure_reason = :failureReason,
                            failure_notes = :failureNotes, cancelled_reason = :cancelledReason,
                            version = version + 1, updated_at = now()
                        WHERE id = :id AND version = :version
                        """)
                .params(params)
                .update() == 1;
        if (updated) {
            for (StopOrder order : stop.orders()) {
                jdbc.sql("""
                                UPDATE stop_orders SET outcome = :outcome, reason = :reason
                                WHERE stop_id = :stopId AND order_id = :orderId
                                """)
                        .param("outcome", order.outcome() == null ? null : order.outcome().name())
                        .param("reason", order.reason())
                        .param("stopId", stop.id())
                        .param("orderId", order.orderId())
                        .update();
            }
        }
        return updated;
    }

    @Override
    public Optional<Stop> findStop(UUID id) {
        return loadStops("WHERE id = :id", Map.of("id", id), "").stream().findFirst();
    }

    @Override
    public Optional<Stop> findStopForUpdate(UUID id) {
        return loadStops("WHERE id = :id", Map.of("id", id), " FOR UPDATE").stream().findFirst();
    }

    @Override
    public List<Stop> stopsOf(UUID routeId) {
        return loadStops("WHERE route_id = :routeId ORDER BY sequence, id", Map.of("routeId", routeId), "");
    }

    @Override
    public Map<UUID, List<Stop>> stopsOf(Collection<UUID> routeIds) {
        Map<UUID, List<Stop>> byRoute = new LinkedHashMap<>();
        routeIds.forEach(id -> byRoute.put(id, new ArrayList<>()));
        if (routeIds.isEmpty()) {
            return byRoute;
        }
        for (Stop stop : loadStops("WHERE route_id IN (:routeIds) ORDER BY route_id, sequence, id",
                Map.of("routeIds", routeIds), "")) {
            byRoute.computeIfAbsent(stop.routeId(), id -> new ArrayList<>()).add(stop);
        }
        return byRoute;
    }

    @Override
    public Optional<Stop> stopOfOrder(UUID orderId) {
        return loadStops("""
                        WHERE status <> 'CANCELLED'
                          AND id IN (SELECT stop_id FROM stop_orders WHERE order_id = :orderId)
                        ORDER BY planned_arrival DESC NULLS LAST, id LIMIT 1""",
                Map.of("orderId", orderId), "").stream().findFirst();
    }

    @Override
    public List<Stop> stopsAtLocation(UUID locationId, LocalDate from, LocalDate to, int limit) {
        return loadStops("""
                        WHERE location_id = :locationId AND status <> 'CANCELLED'
                          AND route_id IN (SELECT id FROM routes WHERE service_date BETWEEN :from AND :to)
                        ORDER BY planned_arrival DESC, id LIMIT :limit""",
                Map.of("locationId", locationId, "from", from, "to", to, "limit", limit), "");
    }

    @Override
    public int lastSequenceOf(UUID routeId) {
        return jdbc.sql("SELECT coalesce(max(sequence), 0) FROM stops WHERE route_id = :routeId")
                .param("routeId", routeId)
                .query(Integer.class)
                .single();
    }

    private List<Stop> loadStops(String where, Map<String, ?> params, String lock) {
        List<StopRow> rows = jdbc.sql("SELECT " + STOP_COLUMNS + " FROM stops " + where + lock)
                .params(params)
                .query(this::mapStopRow)
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<StopOrder>> orders = new HashMap<>();
        jdbc.sql("""
                        SELECT stop_id, order_id, order_ref, outcome, reason FROM stop_orders
                        WHERE stop_id IN (:stopIds) ORDER BY order_ref, order_id
                        """)
                .param("stopIds", rows.stream().map(StopRow::id).toList())
                .query((rs, n) -> {
                    String outcome = rs.getString("outcome");
                    orders.computeIfAbsent(rs.getObject("stop_id", UUID.class), id -> new ArrayList<>())
                            .add(new StopOrder(rs.getObject("order_id", UUID.class), rs.getString("order_ref"),
                                    outcome == null ? null : OrderOutcome.valueOf(outcome), rs.getString("reason")));
                    return null;
                })
                .list();
        return rows.stream().map(row -> row.toStop(orders.getOrDefault(row.id(), List.of()))).toList();
    }

    @Override
    public List<Route> routesOfDriverBefore(UUID driverId, LocalDate before, int limit) {
        return jdbc.sql("SELECT " + ROUTE_COLUMNS + """
                         FROM routes WHERE driver_id = :driverId AND service_date < :before
                        ORDER BY service_date DESC, planned_start DESC, id LIMIT :limit
                        """)
                .param("driverId", driverId)
                .param("before", before)
                .param("limit", limit)
                .query(JdbcDispatchRepository::mapRoute)
                .list();
    }

    @Override
    public boolean saveVehicleCheck(VehicleCheck check) {
        return jdbc.sql("""
                        INSERT INTO vehicle_checks (id, organization_id, route_id, vehicle_id, failed_items, notes,
                            recorded_at)
                        VALUES (:id, :organizationId, :routeId, :vehicleId, :failed, :notes, :recordedAt)
                        ON CONFLICT DO NOTHING
                        """)
                .param("id", check.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("routeId", check.routeId())
                .param("vehicleId", check.vehicleId())
                .param("failed", check.failed().stream().map(Enum::name).toArray(String[]::new))
                .param("notes", check.notes())
                .param("recordedAt", Timestamp.from(check.recordedAt()))
                .update() == 1;
    }

    @Override
    public Optional<VehicleCheck> vehicleCheckOf(UUID routeId) {
        return jdbc.sql("""
                        SELECT id, route_id, vehicle_id, failed_items, notes, recorded_at
                        FROM vehicle_checks WHERE route_id = :routeId
                        """)
                .param("routeId", routeId)
                .query((rs, row) -> new VehicleCheck(rs.getObject("id", UUID.class),
                        rs.getObject("route_id", UUID.class), rs.getObject("vehicle_id", UUID.class),
                        java.util.Arrays.stream((String[]) rs.getArray("failed_items").getArray())
                                .map(CheckItem::valueOf).toList(),
                        rs.getString("notes"), rs.getTimestamp("recorded_at").toInstant()))
                .optional();
    }

    @Override
    public boolean startBreak(RouteBreak routeBreak) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", routeBreak.id());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("routeId", routeBreak.routeId());
        params.put("startedAt", Timestamp.from(routeBreak.startedAt()));
        params.put("lat", routeBreak.point() == null ? null : routeBreak.point().latitude());
        params.put("lon", routeBreak.point() == null ? null : routeBreak.point().longitude());
        // The partial unique index keeps one open break per route; the id makes a resent action harmless
        return jdbc.sql("""
                        INSERT INTO route_breaks (id, organization_id, route_id, started_at, point)
                        VALUES (:id, :organizationId, :routeId, :startedAt,
                            CASE WHEN CAST(:lat AS double precision) IS NULL THEN NULL
                                 ELSE ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography END)
                        ON CONFLICT DO NOTHING
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public Optional<RouteBreak> endBreak(UUID routeId, Instant at) {
        return jdbc.sql("""
                        UPDATE route_breaks SET ended_at = greatest(started_at, :at)
                        WHERE route_id = :routeId AND ended_at IS NULL
                        RETURNING id, route_id, started_at, ended_at, ST_Y(point::geometry) AS lat,
                            ST_X(point::geometry) AS lon
                        """)
                .param("routeId", routeId)
                .param("at", Timestamp.from(at))
                .query(JdbcDispatchRepository::mapBreak)
                .optional();
    }

    @Override
    public Map<UUID, List<RouteBreak>> breaksOf(Collection<UUID> routeIds) {
        Map<UUID, List<RouteBreak>> byRoute = new HashMap<>();
        if (routeIds.isEmpty()) {
            return byRoute;
        }
        jdbc.sql("""
                        SELECT id, route_id, started_at, ended_at, ST_Y(point::geometry) AS lat,
                            ST_X(point::geometry) AS lon
                        FROM route_breaks WHERE route_id IN (:routeIds) ORDER BY started_at
                        """)
                .param("routeIds", routeIds)
                .query(JdbcDispatchRepository::mapBreak)
                .list()
                .forEach(found -> byRoute.computeIfAbsent(found.routeId(), id -> new ArrayList<>()).add(found));
        return byRoute;
    }

    @Override
    public void routeChanged(UUID routeId, Instant at) {
        jdbc.sql("""
                        INSERT INTO route_change_receipts (route_id, organization_id, changed_at)
                        VALUES (:routeId, :organizationId, :at)
                        ON CONFLICT (route_id) DO UPDATE
                            SET changed_at = GREATEST(route_change_receipts.changed_at, EXCLUDED.changed_at)
                        """)
                .param("routeId", routeId)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void routeChangesSeen(UUID routeId, Instant at) {
        // Only what was changed: a route the office never changed has nothing to have seen
        jdbc.sql("""
                        UPDATE route_change_receipts
                        SET seen_at = GREATEST(COALESCE(seen_at, :at), :at)
                        WHERE route_id = :routeId
                        """)
                .param("routeId", routeId)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public Map<UUID, ChangeReceipt> changeReceiptsOf(Collection<UUID> routeIds) {
        Map<UUID, ChangeReceipt> byRoute = new HashMap<>();
        if (routeIds.isEmpty()) {
            return byRoute;
        }
        jdbc.sql("SELECT route_id, changed_at, seen_at FROM route_change_receipts WHERE route_id IN (:routeIds)")
                .param("routeIds", routeIds)
                .query((rs, row) -> {
                    Timestamp seen = rs.getTimestamp("seen_at");
                    return Map.entry(rs.getObject("route_id", UUID.class), new ChangeReceipt(
                            rs.getTimestamp("changed_at").toInstant(), seen == null ? null : seen.toInstant()));
                })
                .list()
                .forEach(entry -> byRoute.put(entry.getKey(), entry.getValue()));
        return byRoute;
    }

    private static Route mapRoute(ResultSet rs, int row) throws SQLException {
        return new Route(rs.getObject("id", UUID.class), rs.getObject("scenario_id", UUID.class),
                rs.getObject("service_date", LocalDate.class), rs.getObject("vehicle_id", UUID.class),
                rs.getString("vehicle_name"), rs.getString("plate"), rs.getObject("driver_id", UUID.class),
                rs.getString("driver_name"), rs.getObject("depot_id", UUID.class), rs.getString("depot_name"),
                new GeoPoint(rs.getDouble("depot_lat"), rs.getDouble("depot_lon")),
                rs.getObject("return_depot_id", UUID.class), rs.getString("return_depot_name"),
                rs.getObject("return_depot_lat") == null ? null
                        : new GeoPoint(rs.getDouble("return_depot_lat"), rs.getDouble("return_depot_lon")),
                RouteStatus.valueOf(rs.getString("status")), instant(rs, "planned_start"),
                instant(rs, "planned_end"), rs.getLong("planned_distance_m"), instant(rs, "started_at"),
                instant(rs, "completed_at"), rs.getObject("odometer_start_km", Integer.class),
                rs.getObject("odometer_end_km", Integer.class), rs.getObject("cash_counted_cents", Long.class),
                instant(rs, "cash_closed_at"), rs.getString("cash_notes"), rs.getString("currency"),
                rs.getInt("version"));
    }

    private StopRow mapStopRow(ResultSet rs, int row) throws SQLException {
        String failure = rs.getString("failure_reason");
        return new StopRow(rs.getObject("id", UUID.class), rs.getObject("route_id", UUID.class),
                rs.getInt("sequence"), rs.getObject("location_id", UUID.class), rs.getString("customer_name"),
                new GeoPoint(rs.getDouble("lat"), rs.getDouble("lon")),
                json.readValue(rs.getString("snapshot"), StopSnapshot.class), rs.getInt("service_seconds"),
                rs.getLong("amount_due_cents"), instant(rs, "planned_arrival"), instant(rs, "planned_departure"),
                StopStatus.valueOf(rs.getString("status")), instant(rs, "arrived_at"), instant(rs, "completed_at"),
                failure == null ? null : FailureReason.valueOf(failure), rs.getString("failure_notes"),
                rs.getString("cancelled_reason"), rs.getInt("version"));
    }

    private record StopRow(UUID id, UUID routeId, int sequence, UUID locationId, String customerName, GeoPoint point,
            StopSnapshot snapshot, int serviceSeconds, long amountDueCents, Instant plannedArrival,
            Instant plannedDeparture, StopStatus status, Instant arrivedAt, Instant completedAt,
            FailureReason failureReason, String failureNotes, String cancelledReason, int version) {

        Stop toStop(List<StopOrder> orders) {
            return new Stop(id, routeId, sequence, locationId, customerName, point, snapshot, serviceSeconds,
                    amountDueCents, plannedArrival, plannedDeparture, status, arrivedAt, completedAt, failureReason,
                    failureNotes, cancelledReason, version, orders);
        }
    }

    private static RouteBreak mapBreak(ResultSet rs, int row) throws SQLException {
        double lat = rs.getDouble("lat");
        GeoPoint point = rs.wasNull() ? null : new GeoPoint(lat, rs.getDouble("lon"));
        return new RouteBreak(rs.getObject("id", UUID.class), rs.getObject("route_id", UUID.class),
                instant(rs, "started_at"), instant(rs, "ended_at"), point);
    }
}
