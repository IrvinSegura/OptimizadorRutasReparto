package com.irvinsegura.routeplanner.orders.infrastructure.persistence;

import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderPriority;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository.PastDemand;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderRepository implements OrderRepository {

    private static final String COLUMNS = """
            id, external_ref, customer_id, location_id, service_date, kind, priority, demand, pickup, window_opens,
            window_closes, required_skills, amount_due_cents, currency, notes, status, version, created_at""";

    // A null filter matches everything; the casts tell PostgreSQL the type of a null parameter
    private static final String FILTER = """
            WHERE (CAST(:date AS date) IS NULL OR service_date = :date)
              AND (CAST(:status AS text) IS NULL OR status = :status)
              AND (CAST(:customerId AS uuid) IS NULL OR customer_id = :customerId)
              AND (CAST(:text AS text) IS NULL OR external_ref ILIKE :text
                   OR customer_id = ANY(:textCustomers))""";

    private final JdbcClient jdbc;

    JdbcOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Order order) {
        jdbc.sql("""
                        INSERT INTO orders (id, organization_id, external_ref, customer_id, location_id, service_date,
                            kind, priority, demand, pickup, window_opens, window_closes, required_skills,
                            amount_due_cents, currency, notes, status, version, created_at, updated_at)
                        VALUES (:id, :organizationId, :externalRef, :customerId, :locationId, :serviceDate, :kind,
                            :priority, :demand, :pickup, :windowOpens, :windowCloses, :skills, :amountDue, :currency,
                            :notes, :status, :version, :createdAt, :createdAt)
                        """)
                .params(parameters(order))
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("externalRef", order.externalRef())
                .param("createdAt", Timestamp.from(order.createdAt()))
                .update();
    }

    @Override
    public boolean update(Order order) {
        return jdbc.sql("""
                        UPDATE orders SET customer_id = :customerId, location_id = :locationId,
                            service_date = :serviceDate, kind = :kind, priority = :priority, demand = :demand,
                            pickup = :pickup, window_opens = :windowOpens, window_closes = :windowCloses,
                            required_skills = :skills, amount_due_cents = :amountDue, currency = :currency,
                            notes = :notes, status = :status, version = version + 1, updated_at = now()
                        WHERE id = :id AND version = :version
                        """)
                .params(parameters(order))
                .update() == 1;
    }

    @Override
    public Optional<Order> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE id = :id")
                .param("id", id)
                .query(JdbcOrderRepository::map)
                .optional();
    }

    @Override
    public List<Order> findByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE id = ANY(:ids)")
                .param("ids", ids.toArray(UUID[]::new))
                .query(JdbcOrderRepository::map)
                .list();
    }

    @Override
    public Map<String, Order> findByExternalRefs(Collection<String> refs) {
        if (refs.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM orders WHERE external_ref = ANY(:refs)")
                .param("refs", refs.toArray(String[]::new))
                .query(JdbcOrderRepository::map)
                .list()
                .stream()
                .collect(Collectors.toMap(Order::externalRef, Function.identity()));
    }

    @Override
    public List<Order> findByDate(LocalDate date, Set<OrderStatus> statuses) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM orders WHERE service_date = :date AND status = ANY(:statuses)
                        ORDER BY created_at, id
                        """)
                .param("date", date)
                .param("statuses", statuses.stream().map(Enum::name).toArray(String[]::new))
                .query(JdbcOrderRepository::map)
                .list();
    }

    @Override
    public List<PastDemand> demandBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT customer_id, location_id, service_date, demand FROM orders
                        WHERE service_date BETWEEN :from AND :to AND status <> 'CANCELLED' AND kind <> 'PICKUP'
                        ORDER BY service_date, location_id
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new PastDemand(rs.getObject("customer_id", UUID.class),
                        rs.getObject("location_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                        longs(rs.getArray("demand"))))
                .list();
    }

    @Override
    public PageResult<Order> search(Filter filter, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        params.put("date", filter.date());
        params.put("status", filter.status() == null ? null : filter.status().name());
        params.put("customerId", filter.customerId());
        params.put("text", filter.text() == null || filter.text().isBlank() ? null
                // Backslash is LIKE's default escape: typed % and _ are matched as themselves
                : "%" + filter.text().strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        params.put("textCustomers", filter.textCustomers().toArray(UUID[]::new));
        long total = jdbc.sql("SELECT count(*) FROM orders " + FILTER).params(params).query(Long.class).single();
        List<Order> items = jdbc.sql("SELECT " + COLUMNS + " FROM orders " + FILTER + """

                        ORDER BY service_date DESC, created_at, id
                        LIMIT :limit OFFSET :offset
                        """)
                .params(params)
                .param("limit", size)
                .param("offset", (long) page * size)
                .query(JdbcOrderRepository::map)
                .list();
        return new PageResult<>(items, total, page, size);
    }

    @Override
    public void recordTransition(UUID orderId, OrderStatus from, OrderStatus to, String cause, Instant at) {
        jdbc.sql("""
                        INSERT INTO order_status_history (organization_id, order_id, from_status, to_status, cause, at)
                        VALUES (:organizationId, :orderId, :from, :to, :cause, :at)
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("orderId", orderId)
                .param("from", from == null ? null : from.name())
                .param("to", to.name())
                .param("cause", cause)
                .param("at", Timestamp.from(at))
                .update();
    }

    private static Map<String, Object> parameters(Order order) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", order.id());
        params.put("customerId", order.customerId());
        params.put("locationId", order.locationId());
        params.put("serviceDate", order.serviceDate());
        params.put("kind", order.kind().name());
        params.put("priority", order.priority().name());
        params.put("demand", order.demand().toArray(Long[]::new));
        params.put("pickup", order.pickup().toArray(Long[]::new));
        params.put("windowOpens", order.window() == null ? null : order.window().opens());
        params.put("windowCloses", order.window() == null ? null : order.window().closes());
        params.put("skills", order.requiredSkills().stream().map(Enum::name).sorted().toArray(String[]::new));
        params.put("amountDue", order.amountDueCents());
        params.put("currency", order.currency());
        params.put("notes", order.notes());
        params.put("status", order.status().name());
        params.put("version", order.version());
        return params;
    }

    private static Order map(ResultSet rs, int row) throws SQLException {
        LocalTime opens = rs.getObject("window_opens", LocalTime.class);
        LocalTime closes = rs.getObject("window_closes", LocalTime.class);
        return new Order(rs.getObject("id", UUID.class), rs.getString("external_ref"),
                rs.getObject("customer_id", UUID.class), rs.getObject("location_id", UUID.class),
                rs.getObject("service_date", LocalDate.class), OrderKind.valueOf(rs.getString("kind")),
                OrderPriority.valueOf(rs.getString("priority")), longs(rs.getArray("demand")),
                longs(rs.getArray("pickup")), opens == null ? null : new TimeWindow(opens, closes),
                Arrays.stream((String[]) rs.getArray("required_skills").getArray())
                        .map(VehicleSkill::valueOf)
                        .collect(Collectors.toSet()),
                (Long) rs.getObject("amount_due_cents"), rs.getString("currency"), rs.getString("notes"),
                OrderStatus.valueOf(rs.getString("status")), rs.getInt("version"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static List<Long> longs(Array array) throws SQLException {
        List<Long> values = new ArrayList<>();
        for (Object value : (Object[]) array.getArray()) {
            values.add(((Number) value).longValue());
        }
        return values;
    }
}
