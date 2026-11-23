package com.irvinsegura.routeplanner.identity.domain.port;

import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.time.Instant;
import java.util.UUID;

public interface AccessTokenIssuer {

    IssuedAccessToken issue(UUID userId, UUID organizationId, OrganizationRole role);

    /**
     * A token for the driver app, which lasts a workday: a driver without signal cannot renew it.
     */
    IssuedAccessToken issueForDriver(UUID driverId, UUID organizationId, UUID deviceId);

    record IssuedAccessToken(String value, Instant expiresAt) {
    }
}
