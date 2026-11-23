package com.irvinsegura.routeplanner.integrations.domain.model;

import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.InvalidIntegrationException;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A key another system calls the API with. Only its hash is kept: the key itself is shown once, when it is made.
 *
 * @param prefix the first characters of the key, so people can tell their keys apart
 * @param lastUsedAt to the minute; null if never used
 */
public record ApiKey(UUID id, String name, String prefix, byte[] keyHash, Set<Scope> scopes, UUID createdBy,
        Instant createdAt, Instant lastUsedAt, Instant revokedAt) {

    /** Every key starts with it, so a leaked one is easy to recognize (e.g. by secret scanners). */
    public static final String MARK = "rpk_";

    static final int MAX_NAME = 60;
    private static final int PREFIX_LENGTH = MARK.length() + 6;

    public ApiKey {
        scopes = Set.copyOf(scopes);
    }

    /** What a key may do. */
    public enum Scope {
        ORDERS_READ("orders:read"),
        ORDERS_WRITE("orders:write"),
        ROUTES_READ("routes:read");

        private final String value;

        Scope(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Scope of(String value) {
            return Arrays.stream(values()).filter(scope -> scope.value.equals(value)).findFirst()
                    .orElseThrow(() -> new InvalidIntegrationException("INVALID_SCOPE", "Unknown scope " + value));
        }
    }

    /** A new key and the one time its secret is seen. */
    public record Issued(ApiKey key, String secret) {
    }

    public static Issued issue(String name, Collection<Scope> scopes, UUID createdBy, Instant now) {
        String cleanName = name == null ? "" : name.strip();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME) {
            throw new InvalidIntegrationException("INVALID_NAME", "Name the key in 1 to " + MAX_NAME + " characters");
        }
        if (scopes == null || scopes.isEmpty()) {
            throw new InvalidIntegrationException("INVALID_SCOPE", "Choose at least one scope");
        }
        String secret = MARK + SecretTokens.generate();
        ApiKey key = new ApiKey(UUID.randomUUID(), cleanName, secret.substring(0, PREFIX_LENGTH),
                SecretTokens.hash(secret), EnumSet.copyOf(scopes), createdBy, now, null, null);
        return new Issued(key, secret);
    }

    /** A presented value that cannot be a key, not worth a database lookup. */
    public static boolean looksLikeKey(String presented) {
        return presented != null && presented.startsWith(MARK) && presented.length() <= 100;
    }

    public boolean revoked() {
        return revokedAt != null;
    }

    public Set<String> scopeValues() {
        return scopes.stream().map(Scope::value).collect(Collectors.toUnmodifiableSet());
    }
}
