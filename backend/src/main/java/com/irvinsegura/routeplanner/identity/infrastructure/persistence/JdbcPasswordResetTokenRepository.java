package com.irvinsegura.routeplanner.identity.infrastructure.persistence;

import com.irvinsegura.routeplanner.identity.domain.port.PasswordResetTokenRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPasswordResetTokenRepository implements PasswordResetTokenRepository {

    private static final String SELECT = "SELECT id, user_id, expires_at, used_at FROM password_reset_tokens ";

    private final JdbcClient jdbc;

    JdbcPasswordResetTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(UUID id, UUID userId, byte[] tokenHash, Instant expiresAt, Instant createdAt) {
        jdbc.sql("""
                        INSERT INTO password_reset_tokens (id, user_id, token_hash, expires_at, created_at)
                        VALUES (:id, :userId, :tokenHash, :expiresAt, :createdAt)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("tokenHash", tokenHash)
                .param("expiresAt", Timestamp.from(expiresAt))
                .param("createdAt", Timestamp.from(createdAt))
                .update();
    }

    @Override
    public Optional<StoredResetToken> findByHashForUpdate(byte[] tokenHash) {
        return jdbc.sql(SELECT + "WHERE token_hash = :tokenHash FOR UPDATE")
                .param("tokenHash", tokenHash)
                .query(JdbcPasswordResetTokenRepository::map)
                .optional();
    }

    @Override
    public Optional<StoredResetToken> findByHash(byte[] tokenHash) {
        return jdbc.sql(SELECT + "WHERE token_hash = :tokenHash")
                .param("tokenHash", tokenHash)
                .query(JdbcPasswordResetTokenRepository::map)
                .optional();
    }

    @Override
    public Optional<Instant> lastCreatedAt(UUID userId) {
        return jdbc.sql("""
                        SELECT created_at FROM password_reset_tokens WHERE user_id = :userId
                        ORDER BY created_at DESC LIMIT 1
                        """)
                .param("userId", userId)
                .query((rs, row) -> rs.getTimestamp(1).toInstant())
                .optional();
    }

    @Override
    public void useAllOf(UUID userId, Instant usedAt) {
        jdbc.sql("UPDATE password_reset_tokens SET used_at = :usedAt WHERE user_id = :userId AND used_at IS NULL")
                .param("usedAt", Timestamp.from(usedAt))
                .param("userId", userId)
                .update();
    }

    @Override
    public int deleteExpiredBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM password_reset_tokens WHERE expires_at < :cutoff")
                .param("cutoff", Timestamp.from(cutoff))
                .update();
    }

    private static StoredResetToken map(ResultSet rs, int row) throws SQLException {
        Timestamp usedAt = rs.getTimestamp("used_at");
        return new StoredResetToken(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getTimestamp("expires_at").toInstant(), usedAt == null ? null : usedAt.toInstant());
    }
}
