package com.irvinsegura.routeplanner.integrations.domain.port;

import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The organization's API keys. The organization must be bound, except to find which one a key belongs to.
 */
public interface ApiKeyRepository {

    /** Saves the key and makes it findable by its hash. */
    void insert(ApiKey key);

    /** Newest first, revoked ones included. */
    List<ApiKey> list();

    Optional<ApiKey> find(UUID id);

    Optional<ApiKey> findByHash(byte[] keyHash);

    /** Works with no organization bound: the only lookup a request with a key can make before one is. */
    Optional<UUID> organizationOf(byte[] keyHash);

    /** Stops the key from working; it stays listed. */
    void revoke(UUID id, Instant at);

    /** Records a use, at most once a minute per key, so busy integrations do not write on every request. */
    void touch(UUID id, Instant at);
}
