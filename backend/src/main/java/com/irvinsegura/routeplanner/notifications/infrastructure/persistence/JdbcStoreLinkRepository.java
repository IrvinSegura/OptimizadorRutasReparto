package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.instant;
import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.timestamp;

import com.irvinsegura.routeplanner.notifications.domain.model.StoreLink;
import com.irvinsegura.routeplanner.notifications.domain.port.StoreLinkRepository;
import com.irvinsegura.routeplanner.shared.crypto.SecretCipher;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStoreLinkRepository implements StoreLinkRepository {

    private static final String COLUMNS = "organization_id, location_id, token, expires_at";

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    JdbcStoreLinkRepository(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public StoreLink saveOrExtend(UUID locationId, String token, Instant expiresAt) {
        UUID organizationId = TenantContext.requireOrganizationId();
        byte[] hash = SecretTokens.hash(token);
        int inserted = jdbc.sql("""
                        INSERT INTO store_links (location_id, organization_id, token_hash, token, expires_at,
                            created_at)
                        VALUES (:locationId, :organizationId, :hash, :token, :expiresAt, now())
                        ON CONFLICT (location_id) DO NOTHING
                        """)
                .param("locationId", locationId)
                .param("organizationId", organizationId)
                .param("hash", hash)
                .param("token", cipher.encrypt(token))
                .param("expiresAt", timestamp(expiresAt))
                .update();
        if (inserted == 1) {
            jdbc.sql("INSERT INTO store_link_keys (token_hash, organization_id) VALUES (:hash, :organizationId)")
                    .param("hash", hash)
                    .param("organizationId", organizationId)
                    .update();
        } else {
            jdbc.sql("""
                            UPDATE store_links SET expires_at = GREATEST(expires_at, :expiresAt)
                            WHERE location_id = :locationId
                            """)
                    .param("locationId", locationId)
                    .param("expiresAt", timestamp(expiresAt))
                    .update();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM store_links WHERE location_id = :locationId")
                .param("locationId", locationId)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<UUID> organizationOfToken(String token) {
        return jdbc.sql("SELECT organization_id FROM store_link_keys WHERE token_hash = :hash")
                .param("hash", SecretTokens.hash(token))
                .query(UUID.class)
                .optional();
    }

    @Override
    public Optional<StoreLink> linkOfToken(String token) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM store_links WHERE token_hash = :hash")
                .param("hash", SecretTokens.hash(token))
                .query(this::map)
                .optional();
    }

    @Override
    public boolean revoke(UUID locationId) {
        List<byte[]> hashes = jdbc.sql("DELETE FROM store_links WHERE location_id = :locationId RETURNING token_hash")
                .param("locationId", locationId)
                .query((rs, row) -> rs.getBytes("token_hash"))
                .list();
        for (byte[] hash : hashes) {
            jdbc.sql("DELETE FROM store_link_keys WHERE token_hash = :hash").param("hash", hash).update();
        }
        return !hashes.isEmpty();
    }

    private StoreLink map(ResultSet rs, int row) throws SQLException {
        return new StoreLink(rs.getObject("organization_id", UUID.class), rs.getObject("location_id", UUID.class),
                cipher.decrypt(rs.getString("token")), instant(rs, "expires_at"));
    }
}
