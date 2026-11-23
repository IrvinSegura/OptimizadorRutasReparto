package com.irvinsegura.routeplanner.identity.infrastructure.security;

import com.irvinsegura.routeplanner.identity.infrastructure.config.IdentityProperties;
import com.irvinsegura.routeplanner.identity.DriverClaims;
import com.irvinsegura.routeplanner.identity.OperatorClaims;
import com.irvinsegura.routeplanner.identity.domain.port.AccessTokenIssuer;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

@Component
class JwtAccessTokenIssuer implements AccessTokenIssuer {

    private final JwtEncoder encoder;
    private final IdentityProperties properties;
    private final Clock clock;

    JwtAccessTokenIssuer(JwtEncoder encoder, IdentityProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public IssuedAccessToken issue(UUID userId, UUID organizationId, OrganizationRole role) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().accessTokenTtl());
        // Nothing personal goes in: a JWT is only signed, so anyone holding it can read it
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.jwt().issuer())
                .subject(userId.toString())
                .id(Ids.newId().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(OperatorClaims.ORGANIZATION, organizationId.toString())
                .claim(OperatorClaims.ROLES, List.of(role.name()))
                .build();
        return sign(claims, expiresAt);
    }

    @Override
    public IssuedAccessToken issueForDriver(UUID driverId, UUID organizationId, UUID deviceId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().driverAccessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.jwt().issuer())
                .subject(driverId.toString())
                .id(Ids.newId().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(OperatorClaims.ORGANIZATION, organizationId.toString())
                .claim(OperatorClaims.ROLES, List.of(DriverClaims.ROLE))
                .claim(DriverClaims.DEVICE, deviceId.toString())
                .build();
        return sign(claims, expiresAt);
    }

    private IssuedAccessToken sign(JwtClaimsSet claims, Instant expiresAt) {
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedAccessToken(token, expiresAt);
    }
}
