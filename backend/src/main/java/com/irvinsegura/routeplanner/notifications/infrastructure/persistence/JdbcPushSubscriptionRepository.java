package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import com.irvinsegura.routeplanner.notifications.domain.model.PushSubscription;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSubscriptionRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPushSubscriptionRepository implements PushSubscriptionRepository {

    private final JdbcClient jdbc;

    JdbcPushSubscriptionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(PushSubscription subscription) {
        jdbc.sql("""
                        INSERT INTO driver_push_subscriptions (device_id, organization_id, driver_id, endpoint, p256dh,
                            auth, created_at)
                        VALUES (:deviceId, :organizationId, :driverId, :endpoint, :p256dh, :auth, now())
                        ON CONFLICT (device_id) DO UPDATE SET endpoint = excluded.endpoint, p256dh = excluded.p256dh,
                            auth = excluded.auth, created_at = excluded.created_at
                        """)
                .param("deviceId", subscription.deviceId())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("driverId", subscription.driverId())
                .param("endpoint", subscription.endpoint())
                .param("p256dh", subscription.p256dh())
                .param("auth", subscription.auth())
                .update();
    }

    @Override
    public void delete(UUID deviceId) {
        jdbc.sql("DELETE FROM driver_push_subscriptions WHERE device_id = :deviceId")
                .param("deviceId", deviceId)
                .update();
    }

    @Override
    public List<PushSubscription> ofDriver(UUID driverId) {
        // A phone the office revoked keeps its subscription row until it is deleted, but gets nothing
        return jdbc.sql("""
                        SELECT s.device_id, s.driver_id, s.endpoint, s.p256dh, s.auth
                        FROM driver_push_subscriptions s
                        JOIN driver_devices d ON d.id = s.device_id
                        WHERE s.driver_id = :driverId AND d.revoked_at IS NULL
                        """)
                .param("driverId", driverId)
                .query((rs, row) -> new PushSubscription(rs.getObject("device_id", UUID.class),
                        rs.getObject("driver_id", UUID.class), rs.getString("endpoint"), rs.getString("p256dh"),
                        rs.getString("auth")))
                .list();
    }
}
