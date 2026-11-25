package com.irvinsegura.routeplanner.sales.infrastructure.persistence;

import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderOffer;
import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderSettings;
import com.irvinsegura.routeplanner.sales.domain.port.AutoOrderRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAutoOrderRepository implements AutoOrderRepository {

    private static final String OFFER_COLUMNS = """
            id, location_id, customer_id, delivery_date, suggested, ordered, confidence, status, order_id, order_ref,
            respond_by, created_at, answered_at
            """;

    private final JdbcClient jdbc;

    JdbcAutoOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AutoOrderSettings> settings() {
        return jdbc.sql("SELECT enabled, send_at, respond_by, min_confidence FROM auto_order_settings")
                .query((rs, row) -> new AutoOrderSettings(rs.getBoolean("enabled"),
                        rs.getTime("send_at").toLocalTime(), rs.getTime("respond_by").toLocalTime(),
                        rs.getString("min_confidence")))
                .optional();
    }

    @Override
    public void saveSettings(AutoOrderSettings settings, Instant at) {
        jdbc.sql("""
                        INSERT INTO auto_order_settings (organization_id, enabled, send_at, respond_by, min_confidence,
                            updated_at)
                        VALUES (:organizationId, :enabled, :sendAt, :respondBy, :minConfidence, :at)
                        ON CONFLICT (organization_id) DO UPDATE SET enabled = EXCLUDED.enabled,
                            send_at = EXCLUDED.send_at, respond_by = EXCLUDED.respond_by,
                            min_confidence = EXCLUDED.min_confidence, updated_at = EXCLUDED.updated_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("enabled", settings.enabled())
                .param("sendAt", Time.valueOf(settings.sendAt()))
                .param("respondBy", Time.valueOf(settings.respondBy()))
                .param("minConfidence", settings.minConfidence())
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public boolean startRound(LocalDate deliveryDate, Instant at) {
        return jdbc.sql("""
                        INSERT INTO auto_order_rounds (organization_id, delivery_date, started_at)
                        VALUES (:organizationId, :deliveryDate, :at)
                        ON CONFLICT DO NOTHING
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("deliveryDate", deliveryDate)
                .param("at", Timestamp.from(at))
                .update() == 1;
    }

    @Override
    public boolean insertIfAbsent(AutoOrderOffer offer) {
        return jdbc.sql("""
                        INSERT INTO auto_order_offers (id, organization_id, location_id, customer_id, delivery_date,
                            suggested, confidence, status, respond_by, created_at)
                        VALUES (:id, :organizationId, :locationId, :customerId, :deliveryDate, :suggested,
                            :confidence, :status, :respondBy, :createdAt)
                        ON CONFLICT (organization_id, location_id, delivery_date) DO NOTHING
                        """)
                .param("id", offer.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("locationId", offer.locationId())
                .param("customerId", offer.customerId())
                .param("deliveryDate", offer.deliveryDate())
                .param("suggested", offer.suggested().toArray(Long[]::new))
                .param("confidence", offer.confidence())
                .param("status", offer.status().name())
                .param("respondBy", Timestamp.from(offer.respondBy()))
                .param("createdAt", Timestamp.from(offer.createdAt()))
                .update() == 1;
    }

    @Override
    public List<AutoOrderOffer> day(LocalDate deliveryDate) {
        return jdbc.sql("SELECT " + OFFER_COLUMNS + " FROM auto_order_offers WHERE delivery_date = :deliveryDate"
                        + " ORDER BY created_at, id")
                .param("deliveryDate", deliveryDate)
                .query(JdbcAutoOrderRepository::map)
                .list();
    }

    @Override
    public Optional<AutoOrderOffer> latestFrom(UUID locationId, LocalDate from) {
        return jdbc.sql("SELECT " + OFFER_COLUMNS + " FROM auto_order_offers"
                        + " WHERE location_id = :locationId AND delivery_date >= :from"
                        + " ORDER BY delivery_date DESC LIMIT 1")
                .param("locationId", locationId)
                .param("from", from)
                .query(JdbcAutoOrderRepository::map)
                .optional();
    }

    @Override
    public Optional<AutoOrderOffer> lock(UUID offerId) {
        return jdbc.sql("SELECT " + OFFER_COLUMNS + " FROM auto_order_offers WHERE id = :id FOR UPDATE")
                .param("id", offerId)
                .query(JdbcAutoOrderRepository::map)
                .optional();
    }

    @Override
    public void answer(UUID offerId, AutoOrderOffer.Status status, List<Long> ordered, UUID orderId, String orderRef,
            Instant at) {
        jdbc.sql("""
                        UPDATE auto_order_offers SET status = :status, ordered = :ordered, order_id = :orderId,
                            order_ref = :orderRef, answered_at = :at
                        WHERE id = :id
                        """)
                .param("id", offerId)
                .param("status", status.name())
                .param("ordered", ordered == null ? null : ordered.toArray(Long[]::new))
                .param("orderId", orderId)
                .param("orderRef", orderRef)
                .param("at", Timestamp.from(at))
                .update();
    }

    private static AutoOrderOffer map(ResultSet rs, int row) throws SQLException {
        Timestamp answered = rs.getTimestamp("answered_at");
        return new AutoOrderOffer(rs.getObject("id", UUID.class), rs.getObject("location_id", UUID.class),
                rs.getObject("customer_id", UUID.class), rs.getObject("delivery_date", LocalDate.class),
                longs(rs.getArray("suggested")), longsOrNull(rs.getArray("ordered")), rs.getString("confidence"),
                AutoOrderOffer.Status.valueOf(rs.getString("status")), rs.getObject("order_id", UUID.class),
                rs.getString("order_ref"), rs.getTimestamp("respond_by").toInstant(),
                rs.getTimestamp("created_at").toInstant(), answered == null ? null : answered.toInstant());
    }

    private static List<Long> longsOrNull(Array array) throws SQLException {
        return array == null ? null : longs(array);
    }

    private static List<Long> longs(Array array) throws SQLException {
        List<Long> values = new ArrayList<>();
        for (Object value : (Object[]) array.getArray()) {
            values.add(((Number) value).longValue());
        }
        return values;
    }
}
