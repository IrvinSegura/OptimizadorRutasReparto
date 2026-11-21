package com.irvinsegura.routeplanner.dispatch.infrastructure.persistence;

import com.irvinsegura.routeplanner.dispatch.domain.port.DriverActionLog;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The action log and the uploaded files: both are keyed by an id the phone generated, and both rely on
 * {@code INSERT ... ON CONFLICT DO NOTHING} so a retry finds what the first attempt left.
 */
@Repository
class JdbcDriverActionLog implements DriverActionLog, DriverFileRepository {

    private final JdbcClient jdbc;

    JdbcDriverActionLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfAbsent(LoggedAction action) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", Ids.newId());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("clientActionId", action.clientActionId());
        params.put("driverId", action.driverId());
        params.put("deviceId", action.deviceId());
        params.put("routeId", action.routeId());
        params.put("stopId", action.stopId());
        params.put("kind", action.kind());
        params.put("payload", action.payload());
        params.put("deviceTime", Timestamp.from(action.deviceTime()));
        params.put("receivedAt", Timestamp.from(action.receivedAt()));
        params.put("result", action.result().name());
        params.put("reason", action.reason());
        return jdbc.sql("""
                        INSERT INTO driver_actions (id, organization_id, client_action_id, driver_id, device_id,
                            route_id, stop_id, kind, payload, device_time, received_at, result, reason)
                        VALUES (:id, :organizationId, :clientActionId, :driverId, :deviceId, :routeId, :stopId, :kind,
                            CAST(:payload AS jsonb), :deviceTime, :receivedAt, :result, :reason)
                        ON CONFLICT (organization_id, client_action_id) DO NOTHING
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public Optional<Outcome> find(UUID clientActionId) {
        return jdbc.sql("SELECT result, reason FROM driver_actions WHERE client_action_id = :id")
                .param("id", clientActionId)
                .query((rs, row) -> new Outcome(Result.valueOf(rs.getString("result")), rs.getString("reason")))
                .optional();
    }

    @Override
    public Map<UUID, Outcome> find(Collection<UUID> clientActionIds) {
        Map<UUID, Outcome> found = new HashMap<>();
        if (clientActionIds.isEmpty()) {
            return found;
        }
        jdbc.sql("SELECT client_action_id, result, reason FROM driver_actions WHERE client_action_id IN (:ids)")
                .param("ids", clientActionIds)
                .query((rs, row) -> found.put(rs.getObject("client_action_id", UUID.class),
                        new Outcome(Result.valueOf(rs.getString("result")), rs.getString("reason"))))
                .list();
        return found;
    }

    @Override
    public boolean insertIfAbsent(DriverFile file) {
        return jdbc.sql("""
                        INSERT INTO driver_files (id, organization_id, driver_id, storage_key, content_type,
                            size_bytes, uploaded_at)
                        VALUES (:id, :organizationId, :driverId, :key, :contentType, :size, :uploadedAt)
                        ON CONFLICT (organization_id, id) DO NOTHING
                        """)
                .param("id", file.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("driverId", file.driverId())
                .param("key", file.storageKey())
                .param("contentType", file.contentType())
                .param("size", file.sizeBytes())
                .param("uploadedAt", Timestamp.from(file.uploadedAt()))
                .update() == 1;
    }

    @Override
    public Optional<DriverFile> file(UUID id) {
        return files(List.of(id)).values().stream().findFirst();
    }

    @Override
    public Map<UUID, DriverFile> files(Collection<UUID> ids) {
        Map<UUID, DriverFile> found = new HashMap<>();
        if (ids.isEmpty()) {
            return found;
        }
        jdbc.sql("""
                        SELECT id, driver_id, storage_key, content_type, size_bytes, uploaded_at FROM driver_files
                        WHERE id IN (:ids)
                        """)
                .param("ids", ids)
                .query((rs, row) -> found.put(rs.getObject("id", UUID.class),
                        new DriverFile(rs.getObject("id", UUID.class), rs.getObject("driver_id", UUID.class),
                                rs.getString("storage_key"), rs.getString("content_type"), rs.getInt("size_bytes"),
                                rs.getTimestamp("uploaded_at").toInstant())))
                .list();
        return found;
    }

    @Override
    public Set<UUID> uploadedBy(UUID driverId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT id FROM driver_files WHERE driver_id = :driverId AND id IN (:ids)")
                .param("driverId", driverId)
                .param("ids", ids)
                .query(UUID.class)
                .list());
    }
}
