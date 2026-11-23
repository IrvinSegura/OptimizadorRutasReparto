package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.time.Instant;
import java.util.UUID;

/**
 * What a successful sign-in, sign-up or refresh hands to the client. The refresh token is in clear here only; the
 * web layer puts it in an HttpOnly cookie and never in a response body.
 */
public record AuthSession(
        String accessToken,
        Instant accessTokenExpiresAt,
        String refreshToken,
        Instant refreshTokenExpiresAt,
        UUID userId,
        UUID organizationId,
        OrganizationRole role) {
}
