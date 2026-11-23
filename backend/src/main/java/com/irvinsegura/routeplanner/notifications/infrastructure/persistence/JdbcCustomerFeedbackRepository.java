package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.instant;
import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.timestamp;

import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DeliveryRating;
import com.irvinsegura.routeplanner.notifications.domain.model.TrackingLink;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.shared.crypto.SecretCipher;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCustomerFeedbackRepository implements CustomerFeedbackRepository {

    private static final String LINK_COLUMNS = "organization_id, stop_id, route_id, token, expires_at";
    private static final String REQUEST_COLUMNS =
            "id, stop_id, route_id, service_date, customer_name, kind, message, preferred_date, created_at, reply,"
                    + " replied_at, replied_by";
    private static final String RATING_COLUMNS = "stop_id, route_id, service_date, score, comment, created_at";

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    JdbcCustomerFeedbackRepository(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public Optional<TrackingLink> linkOfStop(UUID stopId) {
        return jdbc.sql("SELECT " + LINK_COLUMNS + " FROM tracking_links WHERE stop_id = :stopId")
                .param("stopId", stopId)
                .query(this::mapLink)
                .optional();
    }

    @Override
    public List<TrackingLink> linksOfStops(Collection<UUID> stopIds) {
        if (stopIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + LINK_COLUMNS + " FROM tracking_links WHERE stop_id IN (:stopIds)")
                .param("stopIds", stopIds)
                .query(this::mapLink)
                .list();
    }

    @Override
    public TrackingLink saveLinkIfAbsent(TrackingLink link) {
        byte[] hash = SecretTokens.hash(link.token());
        int inserted = jdbc.sql("""
                        INSERT INTO tracking_links (stop_id, organization_id, route_id, token_hash, token, expires_at,
                            created_at)
                        VALUES (:stopId, :organizationId, :routeId, :hash, :token, :expiresAt, now())
                        ON CONFLICT (stop_id) DO NOTHING
                        """)
                .param("stopId", link.stopId())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("routeId", link.routeId())
                .param("hash", hash)
                .param("token", cipher.encrypt(link.token()))
                .param("expiresAt", timestamp(link.expiresAt()))
                .update();
        if (inserted == 1) {
            jdbc.sql("INSERT INTO tracking_link_keys (token_hash, organization_id) VALUES (:hash, :organizationId)")
                    .param("hash", hash)
                    .param("organizationId", TenantContext.requireOrganizationId())
                    .update();
        }
        return linkOfStop(link.stopId()).orElseThrow();
    }

    @Override
    public Optional<UUID> organizationOfToken(String token) {
        return jdbc.sql("SELECT organization_id FROM tracking_link_keys WHERE token_hash = :hash")
                .param("hash", SecretTokens.hash(token))
                .query(UUID.class)
                .optional();
    }

    @Override
    public Optional<TrackingLink> linkOfToken(String token) {
        return jdbc.sql("SELECT " + LINK_COLUMNS + " FROM tracking_links WHERE token_hash = :hash")
                .param("hash", SecretTokens.hash(token))
                .query(this::mapLink)
                .optional();
    }

    @Override
    public boolean rate(DeliveryRating rating) {
        return jdbc.sql("""
                        INSERT INTO delivery_ratings (stop_id, organization_id, route_id, service_date, score, comment,
                            created_at)
                        VALUES (:stopId, :organizationId, :routeId, :serviceDate, :score, :comment, :createdAt)
                        ON CONFLICT (stop_id) DO NOTHING
                        """)
                .param("stopId", rating.stopId())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("routeId", rating.routeId())
                .param("serviceDate", rating.serviceDate())
                .param("score", rating.score())
                .param("comment", rating.comment())
                .param("createdAt", timestamp(rating.createdAt()))
                .update() == 1;
    }

    @Override
    public Optional<DeliveryRating> ratingOf(UUID stopId) {
        return jdbc.sql("SELECT " + RATING_COLUMNS + " FROM delivery_ratings WHERE stop_id = :stopId")
                .param("stopId", stopId)
                .query(JdbcCustomerFeedbackRepository::mapRating)
                .optional();
    }

    @Override
    public List<DeliveryRating> ratingsOn(LocalDate date) {
        return jdbc.sql("SELECT " + RATING_COLUMNS
                        + " FROM delivery_ratings WHERE service_date = :date ORDER BY created_at DESC")
                .param("date", date)
                .query(JdbcCustomerFeedbackRepository::mapRating)
                .list();
    }

    @Override
    public List<DeliveryRating> ratingsBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + RATING_COLUMNS
                        + " FROM delivery_ratings WHERE service_date BETWEEN :from AND :to ORDER BY service_date")
                .param("from", from)
                .param("to", to)
                .query(JdbcCustomerFeedbackRepository::mapRating)
                .list();
    }

    @Override
    public void saveRequest(CustomerRequest request) {
        jdbc.sql("""
                        INSERT INTO customer_requests (id, organization_id, stop_id, route_id, service_date,
                            customer_name, kind, message, preferred_date, created_at)
                        VALUES (:id, :organizationId, :stopId, :routeId, :serviceDate, :customerName, :kind,
                            :message, :preferredDate, :createdAt)
                        """)
                .param("id", request.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("stopId", request.stopId())
                .param("routeId", request.routeId())
                .param("serviceDate", request.serviceDate())
                .param("customerName", request.customerName())
                .param("kind", request.kind().name())
                .param("message", request.message())
                .param("preferredDate", request.preferredDate())
                .param("createdAt", timestamp(request.createdAt()))
                .update();
    }

    @Override
    public Optional<CustomerRequest> findRequest(UUID id) {
        return jdbc.sql("SELECT " + REQUEST_COLUMNS + " FROM customer_requests WHERE id = :id")
                .param("id", id)
                .query(JdbcCustomerFeedbackRepository::mapRequest)
                .optional();
    }

    @Override
    public List<CustomerRequest> requestsBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + REQUEST_COLUMNS
                        + " FROM customer_requests WHERE service_date BETWEEN :from AND :to ORDER BY created_at DESC")
                .param("from", from)
                .param("to", to)
                .query(JdbcCustomerFeedbackRepository::mapRequest)
                .list();
    }

    @Override
    public Map<UUID, CustomerRequest> requests(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("SELECT " + REQUEST_COLUMNS + " FROM customer_requests WHERE id IN (:ids)")
                .param("ids", ids)
                .query(JdbcCustomerFeedbackRepository::mapRequest)
                .stream()
                .collect(java.util.stream.Collectors.toMap(CustomerRequest::id, request -> request));
    }

    @Override
    public boolean saveReply(CustomerRequest request) {
        return jdbc.sql("""
                        UPDATE customer_requests SET reply = :reply, replied_at = :repliedAt, replied_by = :repliedBy
                        WHERE id = :id AND reply IS NULL
                        """)
                .param("id", request.id())
                .param("reply", request.reply())
                .param("repliedAt", timestamp(request.repliedAt()))
                .param("repliedBy", request.repliedBy())
                .update() == 1;
    }

    @Override
    public List<CustomerRequest> requestsOf(UUID stopId) {
        return jdbc.sql("SELECT " + REQUEST_COLUMNS
                        + " FROM customer_requests WHERE stop_id = :stopId ORDER BY created_at")
                .param("stopId", stopId)
                .query(JdbcCustomerFeedbackRepository::mapRequest)
                .list();
    }

    @Override
    public boolean optOut(UUID locationId, String channel, Instant now) {
        return jdbc.sql("""
                        INSERT INTO notification_opt_outs (organization_id, location_id, channel, created_at)
                        VALUES (:organizationId, :locationId, :channel, :now)
                        ON CONFLICT DO NOTHING
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("locationId", locationId)
                .param("channel", channel)
                .param("now", timestamp(now))
                .update() == 1;
    }

    @Override
    public boolean optedOut(UUID locationId, String channel) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM notification_opt_outs
                            WHERE location_id = :locationId AND channel = :channel)
                        """)
                .param("locationId", locationId)
                .param("channel", channel)
                .query(Boolean.class)
                .single();
    }

    private TrackingLink mapLink(ResultSet rs, int row) throws SQLException {
        return new TrackingLink(rs.getObject("organization_id", UUID.class), rs.getObject("stop_id", UUID.class),
                rs.getObject("route_id", UUID.class), cipher.decrypt(rs.getString("token")),
                instant(rs, "expires_at"));
    }

    private static DeliveryRating mapRating(ResultSet rs, int row) throws SQLException {
        return new DeliveryRating(rs.getObject("stop_id", UUID.class), rs.getObject("route_id", UUID.class),
                rs.getObject("service_date", LocalDate.class), rs.getInt("score"), rs.getString("comment"),
                instant(rs, "created_at"));
    }

    private static CustomerRequest mapRequest(ResultSet rs, int row) throws SQLException {
        return new CustomerRequest(rs.getObject("id", UUID.class), rs.getObject("stop_id", UUID.class),
                rs.getObject("route_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                rs.getString("customer_name"), CustomerRequest.Kind.valueOf(rs.getString("kind")),
                rs.getString("message"), rs.getObject("preferred_date", LocalDate.class), instant(rs, "created_at"),
                rs.getString("reply"), instant(rs, "replied_at"), rs.getObject("replied_by", UUID.class));
    }
}
