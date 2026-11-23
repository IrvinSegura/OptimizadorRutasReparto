package com.irvinsegura.routeplanner.integrations.infrastructure.persistence;

import static com.irvinsegura.routeplanner.integrations.infrastructure.persistence.JdbcApiKeyRepository.instant;

import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Delivery;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.DeliveryStatus;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Endpoint;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.EventType;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookRepository;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcWebhookRepository implements WebhookRepository {

    private static final String ENDPOINT_COLUMNS = """
            id, url, description, events, secret, active, created_by, created_at, updated_at\s""";
    private static final String DELIVERY_COLUMNS = """
            id, endpoint_id, event_id, event_type, payload, status, attempts, next_attempt_at, response_status,
            last_error, created_at, updated_at, delivered_at\s""";

    private final JdbcClient jdbc;

    JdbcWebhookRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Endpoint endpoint) {
        jdbc.sql("""
                        INSERT INTO webhook_endpoints (id, organization_id, url, description, events, secret, active,
                            created_by, created_at, updated_at)
                        VALUES (:id, :organizationId, :url, :description, :events, :secret, :active, :createdBy,
                            :createdAt, :updatedAt)""")
                .param("id", endpoint.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("url", endpoint.url().toString())
                .param("description", endpoint.description())
                .param("events", events(endpoint))
                .param("secret", endpoint.secret())
                .param("active", endpoint.active())
                .param("createdBy", endpoint.createdBy())
                .param("createdAt", Timestamp.from(endpoint.createdAt()))
                .param("updatedAt", Timestamp.from(endpoint.updatedAt()))
                .update();
    }

    @Override
    public void update(Endpoint endpoint) {
        jdbc.sql("""
                        UPDATE webhook_endpoints SET url = :url, description = :description, events = :events,
                            secret = :secret, active = :active, updated_at = :updatedAt
                        WHERE organization_id = :organizationId AND id = :id""")
                .param("id", endpoint.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("url", endpoint.url().toString())
                .param("description", endpoint.description())
                .param("events", events(endpoint))
                .param("secret", endpoint.secret())
                .param("active", endpoint.active())
                .param("updatedAt", Timestamp.from(endpoint.updatedAt()))
                .update();
    }

    @Override
    public void delete(UUID id) {
        jdbc.sql("DELETE FROM webhook_endpoints WHERE organization_id = :organizationId AND id = :id")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .update();
    }

    @Override
    public Optional<Endpoint> find(UUID id) {
        return jdbc.sql("SELECT " + ENDPOINT_COLUMNS + """
                         FROM webhook_endpoints WHERE organization_id = :organizationId AND id = :id""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .query(JdbcWebhookRepository::endpoint)
                .optional();
    }

    @Override
    public List<Endpoint> list() {
        return jdbc.sql("SELECT " + ENDPOINT_COLUMNS + """
                         FROM webhook_endpoints WHERE organization_id = :organizationId ORDER BY created_at""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .query(JdbcWebhookRepository::endpoint)
                .list();
    }

    @Override
    public List<Endpoint> subscribedTo(EventType type) {
        return jdbc.sql("SELECT " + ENDPOINT_COLUMNS + """
                         FROM webhook_endpoints
                        WHERE organization_id = :organizationId AND active AND :type = ANY (events)
                        ORDER BY created_at""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("type", type.value())
                .query(JdbcWebhookRepository::endpoint)
                .list();
    }

    @Override
    public boolean queue(Delivery delivery) {
        return jdbc.sql("""
                        INSERT INTO webhook_deliveries (id, organization_id, endpoint_id, event_id, event_type,
                            payload, status, attempts, next_attempt_at, created_at, updated_at)
                        VALUES (:id, :organizationId, :endpointId, :eventId, :eventType, :payload, 'PENDING', 0,
                            :nextAttemptAt, :createdAt, :createdAt)
                        ON CONFLICT (endpoint_id, event_id) DO NOTHING""")
                .param("id", delivery.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("endpointId", delivery.endpointId())
                .param("eventId", delivery.eventId())
                .param("eventType", delivery.eventType().value())
                .param("payload", delivery.payload())
                .param("nextAttemptAt", Timestamp.from(delivery.nextAttemptAt()))
                .param("createdAt", Timestamp.from(delivery.createdAt()))
                .update() > 0;
    }

    @Override
    public List<Due> claimDue(Instant now, Instant leaseUntil, int limit) {
        return jdbc.sql("""
                        WITH claimed AS (
                            UPDATE webhook_deliveries SET next_attempt_at = :leaseUntil, updated_at = :now
                            WHERE id IN (
                                SELECT d.id FROM webhook_deliveries d
                                JOIN webhook_endpoints e ON e.organization_id = d.organization_id
                                    AND e.id = d.endpoint_id
                                WHERE d.organization_id = :organizationId AND d.status = 'PENDING'
                                    AND d.next_attempt_at <= :now AND e.active
                                ORDER BY d.next_attempt_at
                                LIMIT :limit
                                FOR UPDATE OF d SKIP LOCKED)
                            RETURNING *)
                        SELECT c.*, e.url AS endpoint_url, e.secret AS endpoint_secret
                        FROM claimed c
                        JOIN webhook_endpoints e ON e.organization_id = c.organization_id AND e.id = c.endpoint_id
                        ORDER BY c.created_at""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("now", Timestamp.from(now))
                .param("leaseUntil", Timestamp.from(leaseUntil))
                .param("limit", limit)
                .query(JdbcWebhookRepository::due)
                .list();
    }

    @Override
    public Optional<Due> claim(UUID deliveryId, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        WITH claimed AS (
                            UPDATE webhook_deliveries SET next_attempt_at = :leaseUntil, updated_at = :now
                            WHERE id = (
                                SELECT id FROM webhook_deliveries
                                WHERE organization_id = :organizationId AND id = :id AND status = 'PENDING'
                                FOR UPDATE SKIP LOCKED)
                            RETURNING *)
                        SELECT c.*, e.url AS endpoint_url, e.secret AS endpoint_secret
                        FROM claimed c
                        JOIN webhook_endpoints e ON e.organization_id = c.organization_id AND e.id = c.endpoint_id""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", deliveryId)
                .param("now", Timestamp.from(now))
                .param("leaseUntil", Timestamp.from(leaseUntil))
                .query(JdbcWebhookRepository::due)
                .optional();
    }

    @Override
    public void markSucceeded(UUID id, int attempts, int responseStatus, Instant at) {
        finish(id, "SUCCEEDED", attempts, null, responseStatus, null, at);
    }

    @Override
    public void markRetry(UUID id, int attempts, Instant nextAttemptAt, Integer responseStatus, String error,
            Instant at) {
        finish(id, "PENDING", attempts, nextAttemptAt, responseStatus, error, at);
    }

    @Override
    public void markFailed(UUID id, int attempts, Integer responseStatus, String error, Instant at) {
        finish(id, "FAILED", attempts, null, responseStatus, error, at);
    }

    private void finish(UUID id, String status, int attempts, Instant nextAttemptAt, Integer responseStatus,
            String error, Instant at) {
        jdbc.sql("""
                        UPDATE webhook_deliveries SET status = :status, attempts = :attempts,
                            next_attempt_at = :nextAttemptAt, response_status = :responseStatus, last_error = :error,
                            delivered_at = CASE WHEN :status = 'SUCCEEDED' THEN :at ELSE delivered_at END,
                            updated_at = :at
                        WHERE organization_id = :organizationId AND id = :id""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .param("status", status)
                .param("attempts", attempts)
                .param("nextAttemptAt", nextAttemptAt == null ? null : Timestamp.from(nextAttemptAt))
                .param("responseStatus", responseStatus)
                .param("error", error)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void requeue(UUID id, Instant at) {
        jdbc.sql("""
                        UPDATE webhook_deliveries SET status = 'PENDING', next_attempt_at = :at, updated_at = :at
                        WHERE organization_id = :organizationId AND id = :id""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public int failPending(UUID endpointId, String error, Instant at) {
        return jdbc.sql("""
                        UPDATE webhook_deliveries SET status = 'FAILED', next_attempt_at = NULL, last_error = :error,
                            updated_at = :at
                        WHERE organization_id = :organizationId AND endpoint_id = :endpointId
                            AND status = 'PENDING'""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("endpointId", endpointId)
                .param("error", error)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public Optional<Delivery> findDelivery(UUID id) {
        return jdbc.sql("SELECT " + DELIVERY_COLUMNS + """
                         FROM webhook_deliveries WHERE organization_id = :organizationId AND id = :id""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .query(JdbcWebhookRepository::delivery)
                .optional();
    }

    @Override
    public PageResult<Delivery> deliveries(UUID endpointId, int page, int size) {
        UUID organizationId = TenantContext.requireOrganizationId();
        long total = jdbc.sql("""
                        SELECT count(*) FROM webhook_deliveries
                        WHERE organization_id = :organizationId AND endpoint_id = :endpointId""")
                .param("organizationId", organizationId)
                .param("endpointId", endpointId)
                .query(Long.class)
                .single();
        List<Delivery> items = jdbc.sql("SELECT " + DELIVERY_COLUMNS + """
                         FROM webhook_deliveries
                        WHERE organization_id = :organizationId AND endpoint_id = :endpointId
                        ORDER BY created_at DESC, id
                        LIMIT :size OFFSET :offset""")
                .param("organizationId", organizationId)
                .param("endpointId", endpointId)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(JdbcWebhookRepository::delivery)
                .list();
        return new PageResult<>(items, total, page, size);
    }

    @Override
    public Map<UUID, Delivery> latestDeliveries() {
        return jdbc.sql("SELECT DISTINCT ON (endpoint_id) " + DELIVERY_COLUMNS + """
                         FROM webhook_deliveries WHERE organization_id = :organizationId
                        ORDER BY endpoint_id, created_at DESC""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .query(JdbcWebhookRepository::delivery)
                .list().stream()
                .collect(Collectors.toMap(Delivery::endpointId, Function.identity()));
    }

    @Override
    public int deleteFinishedBefore(Instant cutoff) {
        return jdbc.sql("""
                        DELETE FROM webhook_deliveries
                        WHERE organization_id = :organizationId AND status <> 'PENDING' AND updated_at < :cutoff""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("cutoff", Timestamp.from(cutoff))
                .update();
    }

    private static String[] events(Endpoint endpoint) {
        return endpoint.events().stream().map(EventType::value).sorted().toArray(String[]::new);
    }

    private static Endpoint endpoint(ResultSet rs, int row) throws SQLException {
        String[] events = (String[]) rs.getArray("events").getArray();
        return new Endpoint(rs.getObject("id", UUID.class), URI.create(rs.getString("url")),
                rs.getString("description"), Arrays.stream(events).map(EventType::of).collect(Collectors.toSet()),
                rs.getString("secret"), rs.getBoolean("active"), rs.getObject("created_by", UUID.class),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static Delivery delivery(ResultSet rs, int row) throws SQLException {
        return new Delivery(rs.getObject("id", UUID.class), rs.getObject("endpoint_id", UUID.class),
                rs.getObject("event_id", UUID.class), eventType(rs.getString("event_type")), rs.getString("payload"),
                DeliveryStatus.valueOf(rs.getString("status")), rs.getInt("attempts"), instant(rs, "next_attempt_at"),
                rs.getObject("response_status", Integer.class), rs.getString("last_error"), instant(rs, "created_at"),
                instant(rs, "updated_at"), instant(rs, "delivered_at"));
    }

    private static Due due(ResultSet rs, int row) throws SQLException {
        return new Due(delivery(rs, row), rs.getString("endpoint_url"), rs.getString("endpoint_secret"));
    }

    // The ping is never subscribed to, so EventType.of refuses it
    private static EventType eventType(String value) {
        return value.equals(EventType.PING.value()) ? EventType.PING : EventType.of(value);
    }
}
