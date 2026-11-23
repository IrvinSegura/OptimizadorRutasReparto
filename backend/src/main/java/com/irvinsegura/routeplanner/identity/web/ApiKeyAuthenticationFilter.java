package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.shared.security.ApiClients;
import com.irvinsegura.routeplanner.shared.security.ApiClients.ApiClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Signs in a request that brings an API key in {@value ApiClients#HEADER}. A key that is unknown or revoked is
 * refused at once rather than treated as anonymous, so a broken integration hears why. Sending a bearer token as well
 * is refused too: one request, one caller.
 */
class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private final ApiClients clients;
    private final AuthenticationEntryPoint entryPoint;

    ApiKeyAuthenticationFilter(ApiClients clients, AuthenticationEntryPoint entryPoint) {
        this.clients = clients;
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(ApiClients.HEADER);
        if (key == null) {
            chain.doFilter(request, response);
            return;
        }
        if (request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            entryPoint.commence(request, response,
                    new BadCredentialsException("Send either an API key or a bearer token, not both"));
            return;
        }
        Optional<ApiClient> client = clients.authenticate(key.strip());
        if (client.isEmpty()) {
            entryPoint.commence(request, response, new BadCredentialsException("The API key is not valid"));
            return;
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new ApiClientAuthentication(client.get()));
        SecurityContextHolder.setContext(context);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
