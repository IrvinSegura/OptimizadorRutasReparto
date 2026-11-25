package com.irvinsegura.routeplanner.shared.security;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Other systems of a business call the API with a key of their organization instead of a person's token. The
 * integrations module keeps the keys; the security configuration asks here who a presented key belongs to.
 */
public interface ApiClients {

    /** The header that carries the key. */
    String HEADER = "X-Api-Key";

    /** The authority prefix of a key's scopes, e.g. {@code SCOPE_orders:read}. */
    String SCOPE_PREFIX = "SCOPE_";

    /**
     * Who the key belongs to and what it may do; empty when it is unknown or revoked. Works before any organization
     * is bound.
     */
    Optional<ApiClient> authenticate(String presentedKey);

    /**
     * @param scopes e.g. {@code orders:read}, {@code orders:write}, {@code routes:read}
     */
    record ApiClient(UUID keyId, UUID organizationId, Set<String> scopes) {

        public ApiClient {
            scopes = Set.copyOf(scopes);
        }
    }
}
