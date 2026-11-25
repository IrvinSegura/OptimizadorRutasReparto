package com.irvinsegura.routeplanner.sales.infrastructure.persistence;

import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.SalesVisit;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.VisitStatus;
import com.irvinsegura.routeplanner.sales.domain.port.SalesRouteRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSalesRouteRepository implements SalesRouteRepository {

    private static final String VISIT_COLUMNS = """
            v.id, v.route_id, v.location_id, v.customer_id, v.sequence, v.arrives_at, v.departs_at, v.status,
            v.no_order_reason, v.order_id, v.order_ref, v.delivery_date, v.recorded_at
            """;

    private final JdbcClient jdbc;

    JdbcSalesRouteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SalesRoute> day(LocalDate date) {
        return routes("r.visit_date = :date", date, null);
    }

    @Override
    public Optional<SalesRoute> route(LocalDate date, UUID repId) {
        return routes("r.visit_date = :date AND r.rep_id = :repId", date, repId).stream().findFirst();
    }

    @Override
    public boolean anyRecorded(LocalDate date) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM sales_visits v JOIN sales_routes r ON r.id = v.route_id
                            WHERE r.visit_date = :date AND v.status <> 'PENDING')
                        """)
                .param("date", Date.valueOf(date))
                .query(Boolean.class)
                .single();
    }

    @Override
    public void replaceDay(LocalDate date, List<SalesRoute> routes) {
        jdbc.sql("DELETE FROM sales_routes WHERE visit_date = :date")
                .param("date", Date.valueOf(date))
                .update();
        UUID organizationId = TenantContext.requireOrganizationId();
        for (SalesRoute route : routes) {
            jdbc.sql("""
                            INSERT INTO sales_routes (id, organization_id, visit_date, rep_id, leaves_at, returns_at,
                                distance_meters, built_at)
                            VALUES (:id, :organizationId, :date, :repId, :leaves, :returns, :meters, :builtAt)
                            """)
                    .param("id", route.id())
                    .param("organizationId", organizationId)
                    .param("date", Date.valueOf(date))
                    .param("repId", route.repId())
                    .param("leaves", time(route.leavesAt()))
                    .param("returns", time(route.returnsAt()))
                    .param("meters", route.distanceMeters())
                    .param("builtAt", Timestamp.from(route.builtAt()))
                    .update();
            for (SalesVisit visit : route.visits()) {
                jdbc.sql("""
                                INSERT INTO sales_visits (id, organization_id, route_id, location_id, customer_id,
                                    sequence, arrives_at, departs_at)
                                VALUES (:id, :organizationId, :routeId, :locationId, :customerId, :sequence,
                                    :arrives, :departs)
                                """)
                        .param("id", visit.id())
                        .param("organizationId", organizationId)
                        .param("routeId", route.id())
                        .param("locationId", visit.locationId())
                        .param("customerId", visit.customerId())
                        .param("sequence", visit.sequence())
                        .param("arrives", time(visit.arrivesAt()))
                        .param("departs", time(visit.departsAt()))
                        .update();
            }
        }
    }

    @Override
    public Optional<RepVisit> lockVisit(UUID visitId) {
        return jdbc.sql("SELECT " + VISIT_COLUMNS + """
                        , r.rep_id, r.visit_date
                        FROM sales_visits v JOIN sales_routes r ON r.id = v.route_id
                        WHERE v.id = :id
                        FOR UPDATE OF v
                        """)
                .param("id", visitId)
                .query((rs, row) -> new RepVisit(visit(rs), rs.getObject("rep_id", UUID.class),
                        rs.getDate("visit_date").toLocalDate()))
                .optional();
    }

    @Override
    public void record(UUID visitId, VisitStatus status, String noOrderReason, UUID orderId, String orderRef,
            LocalDate deliveryDate, Instant at) {
        jdbc.sql("""
                        UPDATE sales_visits SET status = :status, no_order_reason = :reason, order_id = :orderId,
                            order_ref = :orderRef, delivery_date = :deliveryDate, recorded_at = :at
                        WHERE id = :id
                        """)
                .param("status", status.name())
                .param("reason", noOrderReason)
                .param("orderId", orderId)
                .param("orderRef", orderRef)
                .param("deliveryDate", deliveryDate == null ? null : Date.valueOf(deliveryDate))
                .param("at", Timestamp.from(at))
                .param("id", visitId)
                .update();
    }

    @Override
    public boolean firstTime(UUID actionId, UUID repId, Instant at) {
        return jdbc.sql("""
                        INSERT INTO sales_actions (organization_id, action_id, rep_id, received_at)
                        VALUES (:organizationId, :actionId, :repId, :at)
                        ON CONFLICT (organization_id, action_id) DO NOTHING
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("actionId", actionId)
                .param("repId", repId)
                .param("at", Timestamp.from(at))
                .update() == 1;
    }

    @Override
    public int nextOrderNumber(LocalDate deliveryDate) {
        // The upsert locks the day's row, so reps saving at once get different numbers
        return jdbc.sql("""
                        INSERT INTO sales_order_numbers (organization_id, delivery_date, last_number)
                        VALUES (:organizationId, :deliveryDate, 1)
                        ON CONFLICT (organization_id, delivery_date)
                        DO UPDATE SET last_number = sales_order_numbers.last_number + 1
                        RETURNING last_number
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("deliveryDate", deliveryDate)
                .query(Integer.class)
                .single();
    }

    private List<SalesRoute> routes(String where, LocalDate date, UUID repId) {
        Map<UUID, RouteRow> routes = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT id, visit_date, rep_id, leaves_at, returns_at, distance_meters, built_at
                        FROM sales_routes r WHERE\s""" + where + " ORDER BY rep_id")
                .param("date", Date.valueOf(date))
                .param("repId", repId)
                .query((rs, row) -> new RouteRow(rs.getObject("id", UUID.class), rs.getObject("rep_id", UUID.class),
                        localTime(rs, "leaves_at"), localTime(rs, "returns_at"), rs.getLong("distance_meters"),
                        rs.getTimestamp("built_at").toInstant()))
                .list()
                .forEach(route -> routes.put(route.id(), route));
        if (routes.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<SalesVisit>> visits = new LinkedHashMap<>();
        jdbc.sql("SELECT " + VISIT_COLUMNS + """
                        FROM sales_visits v WHERE v.route_id IN (:routes)
                        ORDER BY v.sequence NULLS LAST, v.location_id
                        """)
                .param("routes", routes.keySet())
                .query((rs, row) -> visit(rs))
                .list()
                .forEach(visit -> visits.computeIfAbsent(visit.routeId(), id -> new ArrayList<>()).add(visit));
        return routes.values().stream()
                .map(route -> new SalesRoute(route.id(), date, route.repId(), route.leaves(), route.returns(),
                        route.meters(), route.builtAt(), visits.getOrDefault(route.id(), List.of())))
                .toList();
    }

    private record RouteRow(UUID id, UUID repId, LocalTime leaves, LocalTime returns, long meters, Instant builtAt) {
    }

    private static SalesVisit visit(ResultSet rs) throws SQLException {
        Date delivery = rs.getDate("delivery_date");
        Timestamp recorded = rs.getTimestamp("recorded_at");
        return new SalesVisit(rs.getObject("id", UUID.class), rs.getObject("route_id", UUID.class),
                rs.getObject("location_id", UUID.class), rs.getObject("customer_id", UUID.class),
                rs.getObject("sequence", Integer.class), localTime(rs, "arrives_at"), localTime(rs, "departs_at"),
                VisitStatus.valueOf(rs.getString("status")), rs.getString("no_order_reason"),
                rs.getObject("order_id", UUID.class), rs.getString("order_ref"), delivery == null ? null : delivery.toLocalDate(),
                recorded == null ? null : recorded.toInstant());
    }

    private static LocalTime localTime(ResultSet rs, String column) throws SQLException {
        Time value = rs.getTime(column);
        return value == null ? null : value.toLocalTime();
    }

    private static Time time(LocalTime value) {
        return value == null ? null : Time.valueOf(value);
    }
}
