package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeStatus;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcNotificationRepository implements NotificationRepository {

    private static final String COLUMNS = """
            id, stop_id, route_id, service_date, kind, channel, recipient, subject, body, template_name,
            template_language, template_parameters::text AS template_parameters, status, attempts, next_attempt_at,
            last_error, provider_message_id, created_at, sent_at""";
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcNotificationRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean queueIfAbsent(Notice notice, UUID referenceId) {
        Map<String, Object> params = new HashMap<>();
        params.put("referenceId", referenceId);
        params.put("id", notice.id());
        params.put("organizationId", TenantContext.requireOrganizationId());
        params.put("stopId", notice.stopId());
        params.put("routeId", notice.routeId());
        params.put("serviceDate", notice.serviceDate());
        params.put("kind", notice.kind().name());
        params.put("channel", notice.channel().name());
        params.put("recipient", notice.recipient());
        params.put("subject", notice.subject());
        params.put("body", notice.body());
        params.put("templateName", notice.templateName());
        params.put("templateLanguage", notice.templateLanguage());
        params.put("parameters", json.writeValueAsString(notice.templateParameters()));
        params.put("status", notice.status().name());
        params.put("nextAttemptAt", timestamp(notice.nextAttemptAt()));
        params.put("now", timestamp(notice.createdAt()));
        return jdbc.sql("""
                        INSERT INTO notifications (id, organization_id, stop_id, route_id, service_date, kind, channel,
                            recipient, subject, body, template_name, template_language, template_parameters, status,
                            attempts, next_attempt_at, created_at, updated_at, reference_id)
                        VALUES (:id, :organizationId, :stopId, :routeId, :serviceDate, :kind, :channel, :recipient,
                            :subject, :body, :templateName, :templateLanguage, CAST(:parameters AS jsonb), :status, 0,
                            :nextAttemptAt, :now, :now, :referenceId)
                        ON CONFLICT (organization_id, stop_id, kind, channel, reference_id) DO NOTHING
                        """)
                .params(params)
                .update() == 1;
    }

    @Override
    public List<Notice> claimDue(Instant now, Instant leaseUntil, int limit) {
        return jdbc.sql("""
                        UPDATE notifications SET next_attempt_at = :leaseUntil, updated_at = :now
                        WHERE id IN (
                            SELECT id FROM notifications
                            WHERE organization_id = :organizationId AND status = 'QUEUED'
                                AND next_attempt_at <= :now
                            ORDER BY next_attempt_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING\s""" + COLUMNS)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("now", timestamp(now))
                .param("leaseUntil", timestamp(leaseUntil))
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    @Override
    public void markSent(UUID id, int attempts, String providerMessageId, Instant now) {
        jdbc.sql("""
                        UPDATE notifications SET status = 'SENT', attempts = :attempts,
                            provider_message_id = :providerMessageId, next_attempt_at = NULL, last_error = NULL,
                            sent_at = :now, updated_at = :now
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("attempts", attempts)
                .param("providerMessageId", providerMessageId)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public void markRetry(UUID id, int attempts, Instant nextAttemptAt, String error, Instant now) {
        jdbc.sql("""
                        UPDATE notifications SET attempts = :attempts, next_attempt_at = :nextAttemptAt,
                            last_error = :error, updated_at = :now
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("attempts", attempts)
                .param("nextAttemptAt", timestamp(nextAttemptAt))
                .param("error", error)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public void markFailed(UUID id, int attempts, String error, Instant now) {
        jdbc.sql("""
                        UPDATE notifications SET status = 'FAILED', attempts = :attempts, next_attempt_at = NULL,
                            last_error = :error, updated_at = :now
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("attempts", attempts)
                .param("error", error)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public void markSkipped(UUID id, String reason, Instant now) {
        jdbc.sql("""
                        UPDATE notifications SET status = 'SKIPPED', next_attempt_at = NULL, last_error = :reason,
                            updated_at = :now
                        WHERE id = :id AND status = 'QUEUED'
                        """)
                .param("id", id)
                .param("reason", reason)
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public void reportStatus(String providerMessageId, NoticeStatus status, String error, Instant now) {
        // Moves forward only: QUEUED < SENT < DELIVERED < READ; a failure counts before the message was delivered
        jdbc.sql("""
                        UPDATE notifications SET status = :status, last_error = COALESCE(:error, last_error),
                            next_attempt_at = NULL, updated_at = :now
                        WHERE organization_id = :organizationId AND provider_message_id = :providerMessageId
                            AND CASE WHEN CAST(:status AS TEXT) = 'FAILED' THEN status IN ('QUEUED', 'SENT')
                                ELSE status <> 'FAILED'
                                    AND array_position(ARRAY['QUEUED', 'SENT', 'DELIVERED', 'READ'], status)
                                        < array_position(ARRAY['QUEUED', 'SENT', 'DELIVERED', 'READ'],
                                            CAST(:status AS TEXT))
                            END
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("providerMessageId", providerMessageId)
                .param("status", status.name())
                .param("error", error == null ? null : Notice.shortError(error))
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public List<Notice> ofStop(UUID stopId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notifications WHERE stop_id = :stopId ORDER BY created_at, kind")
                .param("stopId", stopId)
                .query(this::map)
                .list();
    }

    @Override
    public List<Notice> onDay(LocalDate date) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notifications WHERE service_date = :date ORDER BY created_at")
                .param("date", date)
                .query(this::map)
                .list();
    }

    private Notice map(ResultSet rs, int row) throws SQLException {
        String parameters = rs.getString("template_parameters");
        return new Notice(rs.getObject("id", UUID.class), rs.getObject("stop_id", UUID.class),
                rs.getObject("route_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                NoticeKind.valueOf(rs.getString("kind")), NoticeChannel.valueOf(rs.getString("channel")),
                rs.getString("recipient"), rs.getString("subject"), rs.getString("body"),
                rs.getString("template_name"), rs.getString("template_language"),
                parameters == null ? List.of() : json.readValue(parameters, STRINGS),
                NoticeStatus.valueOf(rs.getString("status")), rs.getInt("attempts"),
                instant(rs, "next_attempt_at"), rs.getString("last_error"), rs.getString("provider_message_id"),
                instant(rs, "created_at"), instant(rs, "sent_at"));
    }

    static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
