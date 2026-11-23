package com.irvinsegura.routeplanner.identity.domain.port;

import com.irvinsegura.routeplanner.identity.domain.model.Email;
import com.irvinsegura.routeplanner.identity.domain.model.Invitation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvitationRepository {

    void insert(Invitation invitation);

    /**
     * Saves acceptance or revocation.
     */
    void update(Invitation invitation);

    /**
     * Locks the row until the transaction ends, so one invitation cannot be accepted twice at the same time.
     */
    Optional<Invitation> findByTokenHashForUpdate(byte[] tokenHash);

    Optional<Invitation> findById(UUID organizationId, UUID id);

    /**
     * Invitations of the organization that can still be accepted, newest first.
     */
    List<Invitation> pending(UUID organizationId, Instant now);

    /**
     * Revokes the pending invitations for this email, so only the newest link works.
     */
    void revokePending(UUID organizationId, Email email, Instant now);
}
