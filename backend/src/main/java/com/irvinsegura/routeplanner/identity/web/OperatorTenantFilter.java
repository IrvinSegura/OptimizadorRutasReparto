package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.identity.DriverClaims;
import com.irvinsegura.routeplanner.identity.OperatorClaims;
import com.irvinsegura.routeplanner.identity.application.DriverDeviceService;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.InvalidDeviceCredentialsException;
import com.irvinsegura.routeplanner.shared.web.TenantScopedChain;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Binds the organization an access token (or API key) was issued for, so the rest of the request runs inside that organization's
 * row-level security scope. A driver's token is also checked against its phone, which may have been revoked since.
 * Requests without a token pass through unbound.
 */
class OperatorTenantFilter extends OncePerRequestFilter {

    private final DriverDeviceService devices;
    private final HandlerExceptionResolver exceptionResolver;

    OperatorTenantFilter(DriverDeviceService devices, HandlerExceptionResolver exceptionResolver) {
        this.devices = devices;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof ApiClientAuthentication apiClient) {
            TenantScopedChain.proceed(apiClient.client().organizationId(), chain, request, response);
            return;
        }
        if (authentication instanceof JwtAuthenticationToken jwt
                && jwt.getToken().getClaimAsString(OperatorClaims.ORGANIZATION) instanceof String organization) {
            UUID organizationId = UUID.fromString(organization);
            if (isDriver(jwt.getToken())) {
                String device = jwt.getToken().getClaimAsString(DriverClaims.DEVICE);
                TenantScopedChain.proceed(organizationId, (req, res) -> {
                    if (device != null && devices.isActive(UUID.fromString(device))) {
                        chain.doFilter(req, res);
                    } else {
                        response.setStatus(HttpStatus.UNAUTHORIZED.value());
                        exceptionResolver.resolveException(request, response, null,
                                new InvalidDeviceCredentialsException());
                    }
                }, request, response);
                return;
            }
            TenantScopedChain.proceed(organizationId, chain, request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isDriver(Jwt token) {
        List<String> roles = token.getClaimAsStringList(OperatorClaims.ROLES);
        return roles != null && roles.contains(DriverClaims.ROLE);
    }
}
