package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.shared.security.ApiClients;
import com.irvinsegura.routeplanner.shared.security.ApiClients.ApiClient;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Another system calling with an API key: no person and no role, only the key's scopes as authorities. Its name keys
 * the rate limit per key.
 */
final class ApiClientAuthentication extends AbstractAuthenticationToken {

    /** Every key holds it, so the security configuration can keep keys to the endpoints made for them. */
    static final String ROLE = "ROLE_API_CLIENT";

    private final transient ApiClient client;

    ApiClientAuthentication(ApiClient client) {
        super(authoritiesOf(client));
        this.client = client;
        setAuthenticated(true);
    }

    ApiClient client() {
        return client;
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public Object getPrincipal() {
        return client;
    }

    @Override
    public String getName() {
        return "api-key:" + client.keyId();
    }

    private static List<GrantedAuthority> authoritiesOf(ApiClient client) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority(ROLE));
        client.scopes().stream().sorted()
                .forEach(scope -> authorities.add(new SimpleGrantedAuthority(ApiClients.SCOPE_PREFIX + scope)));
        return authorities;
    }
}
