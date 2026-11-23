package com.irvinsegura.routeplanner.integrations.infrastructure.persistence;

import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey;
import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey.Scope;
import com.irvinsegura.routeplanner.integrations.domain.port.ApiKeyRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcApiKeyRepository implements ApiKeyRepository {

    private static final String COLUMNS = """
            id, name, prefix, key_hash, scopes, created_by, created_at, last_used_at, revoked_at\s""";

    private final JdbcClient jdbc;

    JdbcApiKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(ApiKey key) {
        UUID organizationId = TenantContext.requireOrganizationId();
        jdbc.sql("""
                        INSERT INTO api_keys (id, organization_id, name, prefix, key_hash, scopes, created_by,
                            created_at)
                        VALUES (:id, :organizationId, :name, :prefix, :hash, :scopes, :createdBy, :createdAt)""")
                .param("id", key.id())
                .param("organizationId", organizationId)
                .param("name", key.name())
                .param("prefix", key.prefix())
                .param("hash", key.keyHash())
                .param("scopes", key.scopeValues().stream().sorted().toArray(String[]::new))
                .param("createdBy", key.createdBy())
                .param("createdAt", Timestamp.from(key.createdAt()))
                .update();
        jdbc.sql("INSERT INTO api_key_lookup (key_hash, organization_id) VALUES (:hash, :organizationId)")
                .param("hash", key.keyHash())
                .param("organizationId", organizationId)
                .update();
    }

    @Override
    public List<ApiKey> list() {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM api_keys WHERE organization_id = :organizationId
                        ORDER BY revoked_at IS NOT NULL, created_at DESC""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .query(JdbcApiKeyRepository::map)
                .list();
    }

    @Override
    public Optional<ApiKey> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM api_keys WHERE organization_id = :organizationId AND id = :id")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .query(JdbcApiKeyRepository::map)
                .optional();
    }

    @Override
    public Optional<ApiKey> findByHash(byte[] keyHash) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM api_keys WHERE organization_id = :organizationId AND key_hash = :hash""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("hash", keyHash)
                .query(JdbcApiKeyRepository::map)
                .optional();
    }

    @Override
    public Optional<UUID> organizationOf(byte[] keyHash) {
        return jdbc.sql("SELECT organization_id FROM api_key_lookup WHERE key_hash = :hash")
                .param("hash", keyHash)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void revoke(UUID id, Instant at) {
        UUID organizationId = TenantContext.requireOrganizationId();
        jdbc.sql("""
                        UPDATE api_keys SET revoked_at = :at
                        WHERE organization_id = :organizationId AND id = :id AND revoked_at IS NULL""")
                .param("organizationId", organizationId)
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
        // Nothing to find it by any more: a later request with it fails before touching the organization
        jdbc.sql("""
                        DELETE FROM api_key_lookup
                        WHERE organization_id = :organizationId
                            AND key_hash = (SELECT key_hash FROM api_keys WHERE organization_id = :organizationId
                                AND id = :id)""")
                .param("organizationId", organizationId)
                .param("id", id)
                .update();
    }

    @Override
    public void touch(UUID id, Instant at) {
        jdbc.sql("""
                        UPDATE api_keys SET last_used_at = :at
                        WHERE organization_id = :organizationId AND id = :id
                            AND (last_used_at IS NULL OR last_used_at < :aMinuteBefore)""")
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("id", id)
                .param("at", Timestamp.from(at))
                .param("aMinuteBefore", Timestamp.from(at.minusSeconds(60)))
                .update();
    }

    private static ApiKey map(ResultSet rs, int row) throws SQLException {
        String[] scopes = (String[]) rs.getArray("scopes").getArray();
        return new ApiKey(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("prefix"),
                rs.getBytes("key_hash"), Arrays.stream(scopes).map(Scope::of).collect(Collectors.toSet()),
                rs.getObject("created_by", UUID.class), instant(rs, "created_at"), instant(rs, "last_used_at"),
                instant(rs, "revoked_at"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
