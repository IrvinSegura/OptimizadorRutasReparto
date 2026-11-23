package com.irvinsegura.routeplanner.identity.domain.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetTokenRepository {

    void insert(UUID id, UUID userId, byte[] tokenHash, Instant expiresAt, Instant createdAt);

    /**
     * Locks the row until the transaction ends, so a link is used once even when sent twice at the same time.
     */
    Optional<StoredResetToken> findByHashForUpdate(byte[] tokenHash);

    Optional<StoredResetToken> findByHash(byte[] tokenHash);

    /** When the user's latest link was asked for; empty if never. */
    Optional<Instant> lastCreatedAt(UUID userId);

    /** Every unused link of the user stops working. */
    void useAllOf(UUID userId, Instant usedAt);

    int deleteExpiredBefore(Instant cutoff);

    record StoredResetToken(UUID id, UUID userId, Instant expiresAt, Instant usedAt) {

        public boolean usableAt(Instant now) {
            return usedAt == null && now.isBefore(expiresAt);
        }
    }
}
