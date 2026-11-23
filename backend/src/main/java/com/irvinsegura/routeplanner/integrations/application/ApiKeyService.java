package com.irvinsegura.routeplanner.integrations.application;

import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey;
import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey.Issued;
import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey.Scope;
import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.ApiKeyNotFoundException;
import com.irvinsegura.routeplanner.integrations.domain.port.ApiKeyRepository;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.security.ApiClients;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The organization's API keys, and who a presented key belongs to. Making and revoking keys needs the organization
 * bound; recognizing one does not.
 */
@Service
public class ApiKeyService implements ApiClients {

    private final ApiKeyRepository keys;
    private final TransactionTemplate transactions;
    private final Clock clock;

    ApiKeyService(ApiKeyRepository keys, PlatformTransactionManager transactionManager, Clock clock) {
        this.keys = keys;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ApiKeyView> list() {
        return keys.list().stream().map(ApiKeyService::view).toList();
    }

    /** A new key; its secret is in the answer and nowhere else. */
    @Transactional
    public IssuedKey create(String name, Collection<String> scopes, UUID createdBy) {
        Issued issued = ApiKey.issue(name, scopes == null ? List.of() : scopes.stream().map(Scope::of).toList(),
                createdBy, clock.instant());
        keys.insert(issued.key());
        return new IssuedKey(view(issued.key()), issued.secret());
    }

    @Transactional
    public void revoke(UUID id) {
        ApiKey key = keys.find(id).orElseThrow(ApiKeyNotFoundException::new);
        if (!key.revoked()) {
            keys.revoke(id, clock.instant());
        }
    }

    @Override
    public Optional<ApiClient> authenticate(String presentedKey) {
        if (!ApiKey.looksLikeKey(presentedKey)) {
            return Optional.empty();
        }
        byte[] hash = SecretTokens.hash(presentedKey);
        Optional<UUID> organization = transactions.execute(status -> keys.organizationOf(hash));
        if (organization == null || organization.isEmpty()) {
            return Optional.empty();
        }
        UUID organizationId = organization.get();
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            Optional<ApiKey> key = keys.findByHash(hash).filter(found -> !found.revoked());
            key.ifPresent(found -> keys.touch(found.id(), clock.instant()));
            return key.map(found -> new ApiClient(found.id(), organizationId, found.scopeValues()));
        }));
    }

    private static ApiKeyView view(ApiKey key) {
        return new ApiKeyView(key.id(), key.name(), key.prefix(), key.scopeValues().stream().sorted().toList(),
                key.createdAt(), key.lastUsedAt(), key.revokedAt());
    }

    /**
     * @param prefix the start of the key, to tell keys apart; the rest is never shown again
     */
    public record ApiKeyView(UUID id, String name, String prefix, List<String> scopes, Instant createdAt,
            Instant lastUsedAt, Instant revokedAt) {
    }

    /** @param key the whole key: shown this once */
    public record IssuedKey(ApiKeyView apiKey, String key) {
    }
}
