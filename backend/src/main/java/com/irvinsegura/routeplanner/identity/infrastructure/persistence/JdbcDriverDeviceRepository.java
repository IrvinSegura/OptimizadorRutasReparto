package com.irvinsegura.routeplanner.identity.infrastructure.persistence;

import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice;
import com.irvinsegura.routeplanner.identity.domain.port.DriverDeviceRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDriverDeviceRepository implements DriverDeviceRepository {

    private static final String COLUMNS = """
            id, driver_id, name, activation_hash, activation_expires_at, secret_hash, pin_hash, failed_pin_attempts,
            locked_until, activated_at, last_seen_at, revoked_at, created_by, created_at""";

    private final JdbcClient jdbc;

    JdbcDriverDeviceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(DriverDevice device) {
        jdbc.sql("""
                        INSERT INTO driver_devices (id, organization_id, driver_id, name, activation_hash,
                            activation_expires_at, secret_hash, pin_hash, failed_pin_attempts, locked_until,
                            activated_at, last_seen_at, revoked_at, created_by, created_at)
                        VALUES (:id, :organizationId, :driverId, :name, :activationHash, :activationExpiresAt,
                            :secretHash, :pinHash, :failedPinAttempts, :lockedUntil, :activatedAt, :lastSeenAt,
                            :revokedAt, :createdBy, :createdAt)
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("driverId", device.driverId())
                .param("createdBy", device.createdBy())
                .param("createdAt", Timestamp.from(device.createdAt()))
                .params(mutable(device))
                .update();
    }

    @Override
    public void update(DriverDevice device) {
        jdbc.sql("""
                        UPDATE driver_devices SET name = :name, activation_hash = :activationHash,
                            activation_expires_at = :activationExpiresAt, secret_hash = :secretHash,
                            pin_hash = :pinHash, failed_pin_attempts = :failedPinAttempts,
                            locked_until = :lockedUntil, activated_at = :activatedAt, last_seen_at = :lastSeenAt,
                            revoked_at = :revokedAt
                        WHERE id = :id
                        """)
                .params(mutable(device))
                .update();
    }

    @Override
    public Optional<DriverDevice> findByIdForUpdate(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM driver_devices WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(JdbcDriverDeviceRepository::map)
                .optional();
    }

    @Override
    public Optional<DriverDevice> findByActivationHashForUpdate(byte[] activationHash) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM driver_devices WHERE activation_hash = :hash FOR UPDATE")
                .param("hash", activationHash)
                .query(JdbcDriverDeviceRepository::map)
                .optional();
    }

    @Override
    public List<DriverDevice> activatedOf(UUID driverId) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM driver_devices
                        WHERE driver_id = :driverId AND activated_at IS NOT NULL
                        ORDER BY activated_at DESC
                        """)
                .param("driverId", driverId)
                .query(JdbcDriverDeviceRepository::map)
                .list();
    }

    @Override
    public void deletePendingOf(UUID driverId) {
        jdbc.sql("DELETE FROM driver_devices WHERE driver_id = :driverId AND activated_at IS NULL")
                .param("driverId", driverId)
                .update();
    }

    @Override
    public boolean isActive(UUID deviceId) {
        return jdbc.sql("""
                        SELECT count(*) FROM driver_devices
                        WHERE id = :id AND activated_at IS NOT NULL AND revoked_at IS NULL
                        """)
                .param("id", deviceId)
                .query(Integer.class)
                .single() == 1;
    }

    private static Map<String, Object> mutable(DriverDevice device) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", device.id());
        params.put("name", device.name());
        params.put("activationHash", device.activationHash());
        params.put("activationExpiresAt", timestamp(device.activationExpiresAt()));
        params.put("secretHash", device.secretHash());
        params.put("pinHash", device.pinHash());
        params.put("failedPinAttempts", device.failedPinAttempts());
        params.put("lockedUntil", timestamp(device.lockedUntil()));
        params.put("activatedAt", timestamp(device.activatedAt()));
        params.put("lastSeenAt", timestamp(device.lastSeenAt()));
        params.put("revokedAt", timestamp(device.revokedAt()));
        return params;
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static DriverDevice map(ResultSet rs, int row) throws SQLException {
        return new DriverDevice(rs.getObject("id", UUID.class), rs.getObject("driver_id", UUID.class),
                rs.getString("name"), rs.getBytes("activation_hash"), instant(rs, "activation_expires_at"),
                rs.getBytes("secret_hash"), rs.getString("pin_hash"), rs.getInt("failed_pin_attempts"),
                instant(rs, "locked_until"), instant(rs, "activated_at"), instant(rs, "last_seen_at"),
                instant(rs, "revoked_at"), rs.getObject("created_by", UUID.class), instant(rs, "created_at"));
    }
}
