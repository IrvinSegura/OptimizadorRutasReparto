package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.StoreLink;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface StoreLinkRepository {

    /**
     * The place's link, created with this token if it had none, and valid at least until {@code expiresAt}.
     */
    StoreLink saveOrExtend(UUID locationId, String token, Instant expiresAt);

    /** Answers before any organization is bound: only the hash of the token is looked up. */
    Optional<UUID> organizationOfToken(String token);

    Optional<StoreLink> linkOfToken(String token);

    /**
     * Ends the place's link at once; the next notice or share creates a new one.
     *
     * @return whether it had one
     */
    boolean revoke(UUID locationId);
}
