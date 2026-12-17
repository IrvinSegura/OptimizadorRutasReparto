package com.irvinsegura.routeplanner.identity.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/**
 * The decoder reads expiry on the application's clock, the one the issuer sets it with. Tokens here are issued long
 * before the wall clock's now, so a decoder on the system clock would find every one expired.
 */
class JwtConfigurationTest {

    private static final String ISSUER = "route-planner";
    private static final Duration TTL = Duration.ofMinutes(15);
    private static final Instant ISSUED = Instant.parse("2026-01-15T04:53:00Z");

    private final JwtConfiguration configuration = new JwtConfiguration();
    private final IdentityProperties properties = properties();
    private final KeyPair keys = configuration.jwtSigningKeyPair(properties, new DefaultResourceLoader());

    @Test
    void aTokenIsAcceptedUntilItExpiresOnTheApplicationsClock() {
        String token = token(ISSUER, keys);

        assertThat(decoderAt(ISSUED.plus(Duration.ofMinutes(5))).decode(token).getSubject()).isEqualTo("someone");
        // Past expiry and the minute of clock skew the default validator allows
        assertThatThrownBy(() -> decoderAt(ISSUED.plus(TTL).plusSeconds(61)).decode(token))
                .isInstanceOf(JwtValidationException.class);
    }

    @Test
    void aTokenFromAnotherIssuerIsRejected() {
        String token = token("someone-else", keys);

        assertThatThrownBy(() -> decoderAt(ISSUED).decode(token)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void aTokenSignedWithAnotherKeyOrNoneIsRejected() {
        KeyPair other = configuration.jwtSigningKeyPair(properties, new DefaultResourceLoader());
        String forged = token(ISSUER, other);
        String signed = token(ISSUER, keys);
        String unsigned = base64Url("{\"alg\":\"none\"}") + "." + signed.split("\\.")[1] + ".";

        assertThatThrownBy(() -> decoderAt(ISSUED).decode(forged)).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoderAt(ISSUED).decode(unsigned)).isInstanceOf(BadJwtException.class);
    }

    private JwtDecoder decoderAt(Instant now) {
        return configuration.jwtDecoder(keys, properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private String token(String issuer, KeyPair signingKeys) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("someone")
                .issuedAt(ISSUED)
                .expiresAt(ISSUED.plus(TTL))
                .build();
        return configuration.jwtEncoder(signingKeys)
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
                .getTokenValue();
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static IdentityProperties properties() {
        return new IdentityProperties(new IdentityProperties.Jwt(ISSUER, TTL, Duration.ofHours(14), null, null, true),
                Duration.ofDays(14), 10, new IdentityProperties.Lockout(5, Duration.ofMinutes(15)),
                new IdentityProperties.RefreshTokenCookie("routeplanner_refresh", true, "Strict"));
    }
}
