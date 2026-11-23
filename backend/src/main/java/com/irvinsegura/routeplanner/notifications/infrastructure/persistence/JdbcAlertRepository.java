package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.instant;
import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.timestamp;

import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.port.AlertRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAlertRepository implements AlertRepository {

    private static final String COLUMNS = """
            id, service_date, route_id, stop_id, kind, dedupe_key, vehicle_name, customer_name, minutes_late,
            distance_m, reason, detail, created_at, acknowledged_at, acknowledged_by, resolved_at""";

    private final JdbcClient jdbc;

    JdbcAlertRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean raiseIfAbsent(DispatchAlert alert) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", alert.id());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("serviceDate", alert.serviceDate());
        params.put("routeId", alert.routeId());
        params.put("stopId", alert.stopId());
        params.put("kind", alert.kind().name());
        params.put("dedupeKey", alert.dedupeKey());
        params.put("vehicleName", alert.vehicleName());
        params.put("customerName", alert.customerName());
        params.put("minutesLate", alert.minutesLate());
        params.put("distance", alert.distanceMeters());
        params.put("reason", alert.reason());
        params.put("detail", alert.detail());
        params.put("createdAt", timestamp(alert.createdAt()));
        return jdbc.sql("""
                        INSERT INTO dispatch_alerts (id, organization_id, service_date, route_id, stop_id, kind,
                            dedupe_key, vehicle_name, customer_name, minutes_late, distance_m, reason, detail, created_at)
                        VALUES (:id, :organizationId, :serviceDate, :routeId, :stopId, :kind, :dedupeKey,
                            :vehicleName, :customerName, :minutesLate, :distance, :reason, :detail, :createdAt)
                        ON CONFLICT (organization_id, dedupe_key) DO NOTHING
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public List<DispatchAlert> onDay(LocalDate date) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM dispatch_alerts
                        WHERE service_date = :date
                        ORDER BY created_at DESC
                        """)
                .param("date", date)
                .query(JdbcAlertRepository::map)
                .list();
    }

    @Override
    public Map<String, DispatchAlert> byKeys(Collection<String> dedupeKeys) {
        if (dedupeKeys.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM dispatch_alerts WHERE dedupe_key IN (:keys)")
                .param("keys", dedupeKeys)
                .query(JdbcAlertRepository::map)
                .stream()
                .collect(Collectors.toMap(DispatchAlert::dedupeKey, alert -> alert));
    }

    @Override
    public boolean acknowledge(UUID alertId, UUID userId, Instant now) {
        return jdbc.sql("""
                        UPDATE dispatch_alerts SET acknowledged_at = COALESCE(acknowledged_at, :now),
                            acknowledged_by = COALESCE(acknowledged_by, :userId)
                        WHERE id = :id
                        """)
                .param("id", alertId)
                .param("userId", userId)
                .param("now", timestamp(now))
                .update() == 1;
    }

    @Override
    public void acknowledgeByKey(String dedupeKey, UUID userId, Instant now) {
        jdbc.sql("""
                        UPDATE dispatch_alerts SET acknowledged_at = COALESCE(acknowledged_at, :now),
                            acknowledged_by = COALESCE(acknowledged_by, :userId)
                        WHERE dedupe_key = :dedupeKey
                        """)
                .param("dedupeKey", dedupeKey)
                .param("userId", userId)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public int resolveForStop(UUID stopId, Instant now) {
        return jdbc.sql("""
                        UPDATE dispatch_alerts SET resolved_at = :now
                        WHERE stop_id = :stopId AND kind IN ('RUNNING_LATE', 'OFF_ROUTE') AND resolved_at IS NULL
                        """)
                .param("stopId", stopId)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public int resolveForRoute(UUID routeId, Instant now) {
        return jdbc.sql("""
                        UPDATE dispatch_alerts SET resolved_at = :now
                        WHERE route_id = :routeId AND kind IN ('RUNNING_LATE', 'OFF_ROUTE') AND resolved_at IS NULL
                        """)
                .param("routeId", routeId)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public void resolve(Collection<UUID> alertIds, Instant now) {
        if (alertIds.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE dispatch_alerts SET resolved_at = :now WHERE id IN (:ids) AND resolved_at IS NULL")
                .param("ids", alertIds)
                .param("now", timestamp(now))
                .update();
    }

    private static DispatchAlert map(ResultSet rs, int row) throws SQLException {
        return new DispatchAlert(rs.getObject("id", UUID.class), rs.getObject("service_date", LocalDate.class),
                rs.getObject("route_id", UUID.class), rs.getObject("stop_id", UUID.class),
                DispatchAlert.Kind.valueOf(rs.getString("kind")), rs.getString("dedupe_key"),
                rs.getString("vehicle_name"), rs.getString("customer_name"), rs.getObject("minutes_late", Integer.class),
                rs.getObject("distance_m", Integer.class), rs.getString("reason"), rs.getString("detail"), instant(rs, "created_at"),
                instant(rs, "acknowledged_at"), rs.getObject("acknowledged_by", UUID.class), instant(rs, "resolved_at"));
    }
}
