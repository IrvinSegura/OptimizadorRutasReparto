package com.irvinsegura.routeplanner.dispatch.infrastructure.persistence;

import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.instant;
import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.timestamp;
import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.uuids;

import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentKind;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.MessageAuthor;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Incidents and their threads in {@code incidents} and {@code incident_messages}.
 */
@Repository
class JdbcIncidentRepository implements IncidentRepository {

    private static final String INCIDENT_COLUMNS = """
            i.id, i.route_id, i.stop_id, i.kind, i.description, i.photo_file_ids, ST_Y(i.point::geometry) AS lat,
            ST_X(i.point::geometry) AS lon, i.status, i.reported_at, i.resolved_by, i.resolved_at, i.resolution""";

    private final JdbcClient jdbc;

    JdbcIncidentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIncident(Incident incident) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", incident.id());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("routeId", incident.routeId());
        params.put("stopId", incident.stopId());
        params.put("kind", incident.kind().name());
        params.put("description", incident.description());
        params.put("photos", incident.photoFileIds().toArray(UUID[]::new));
        params.put("lat", incident.point() == null ? null : incident.point().latitude());
        params.put("lon", incident.point() == null ? null : incident.point().longitude());
        params.put("status", incident.status().name());
        params.put("reportedAt", Timestamp.from(incident.reportedAt()));
        return jdbc.sql("""
                        INSERT INTO incidents (id, organization_id, route_id, stop_id, kind, description,
                            photo_file_ids, point, status, reported_at)
                        VALUES (:id, :organizationId, :routeId, :stopId, :kind, :description, :photos,
                            CASE WHEN CAST(:lat AS double precision) IS NULL THEN NULL
                                 ELSE ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography END,
                            :status, :reportedAt)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public void updateIncident(Incident incident) {
        jdbc.sql("""
                        UPDATE incidents SET status = :status, resolved_by = :resolvedBy, resolved_at = :resolvedAt,
                            resolution = :resolution
                        WHERE id = :id
                        """)
                .param("status", incident.status().name())
                .param("resolvedBy", incident.resolvedBy())
                .param("resolvedAt", timestamp(incident.resolvedAt()))
                .param("resolution", incident.resolution())
                .param("id", incident.id())
                .update();
    }

    @Override
    public Optional<Incident> findIncident(UUID id) {
        return jdbc.sql("SELECT " + INCIDENT_COLUMNS + " FROM incidents i WHERE i.id = :id")
                .param("id", id)
                .query(JdbcIncidentRepository::mapIncident)
                .optional();
    }

    @Override
    public List<Incident> incidentsOf(Collection<UUID> routeIds) {
        if (routeIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + INCIDENT_COLUMNS
                        + " FROM incidents i WHERE i.route_id IN (:routeIds) ORDER BY i.reported_at DESC")
                .param("routeIds", routeIds)
                .query(JdbcIncidentRepository::mapIncident)
                .list();
    }

    @Override
    public List<Incident> incidentsOn(LocalDate date, IncidentStatus status) {
        return jdbc.sql("SELECT " + INCIDENT_COLUMNS + """
                         FROM incidents i JOIN routes r ON r.id = i.route_id
                        WHERE r.service_date = :date AND (CAST(:status AS text) IS NULL OR i.status = :status)
                        ORDER BY i.reported_at DESC
                        """)
                .param("date", date)
                .param("status", status == null ? null : status.name())
                .query(JdbcIncidentRepository::mapIncident)
                .list();
    }

    @Override
    public List<InboxIncident> incidentsBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + INCIDENT_COLUMNS + """
                        , r.service_date, r.vehicle_name, r.driver_name, s.customer_name
                         FROM incidents i JOIN routes r ON r.id = i.route_id LEFT JOIN stops s ON s.id = i.stop_id
                        WHERE r.service_date BETWEEN :from AND :to
                        ORDER BY i.reported_at DESC
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new InboxIncident(mapIncident(rs, row),
                        rs.getObject("service_date", LocalDate.class), rs.getString("vehicle_name"),
                        rs.getString("driver_name"), rs.getString("customer_name")))
                .list();
    }

    @Override
    public boolean insertIncidentMessage(IncidentMessage message) {
        return jdbc.sql("""
                        INSERT INTO incident_messages (id, organization_id, incident_id, author, author_id, body,
                            created_at)
                        VALUES (:id, :organizationId, :incidentId, :author, :authorId, :body, :createdAt)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", message.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("incidentId", message.incidentId())
                .param("author", message.author().name())
                .param("authorId", message.authorId())
                .param("body", message.body())
                .param("createdAt", Timestamp.from(message.createdAt()))
                .update() == 1;
    }

    @Override
    public List<IncidentMessage> messagesOf(UUID incidentId) {
        return jdbc.sql("""
                        SELECT id, incident_id, author, author_id, body, created_at FROM incident_messages
                        WHERE incident_id = :incidentId ORDER BY created_at, id
                        """)
                .param("incidentId", incidentId)
                .query((rs, row) -> new IncidentMessage(rs.getObject("id", UUID.class),
                        rs.getObject("incident_id", UUID.class), MessageAuthor.valueOf(rs.getString("author")),
                        rs.getObject("author_id", UUID.class), rs.getString("body"), instant(rs, "created_at")))
                .list();
    }

    @Override
    public Map<UUID, ThreadStatus> threadsOf(Collection<UUID> incidentIds) {
        if (incidentIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ThreadStatus> threads = new HashMap<>();
        jdbc.sql("""
                        SELECT incident_id, count(*) AS messages,
                            (array_agg(author ORDER BY created_at DESC, id DESC))[1] AS last_author,
                            (array_agg(body ORDER BY created_at DESC, id DESC))[1] AS last_body,
                            max(created_at) AS last_at
                        FROM incident_messages WHERE incident_id IN (:incidentIds) GROUP BY incident_id
                        """)
                .param("incidentIds", incidentIds)
                .query(rs -> {
                    threads.put(rs.getObject("incident_id", UUID.class), new ThreadStatus(rs.getInt("messages"),
                            MessageAuthor.valueOf(rs.getString("last_author")), rs.getString("last_body"),
                            instant(rs, "last_at")));
                });
        return threads;
    }

    private static Incident mapIncident(ResultSet rs, int row) throws SQLException {
        double lat = rs.getDouble("lat");
        GeoPoint point = rs.wasNull() ? null : new GeoPoint(lat, rs.getDouble("lon"));
        return new Incident(rs.getObject("id", UUID.class), rs.getObject("route_id", UUID.class),
                rs.getObject("stop_id", UUID.class), IncidentKind.valueOf(rs.getString("kind")),
                rs.getString("description"), uuids(rs.getArray("photo_file_ids")), point,
                IncidentStatus.valueOf(rs.getString("status")), instant(rs, "reported_at"),
                rs.getObject("resolved_by", UUID.class), instant(rs, "resolved_at"), rs.getString("resolution"));
    }
}
