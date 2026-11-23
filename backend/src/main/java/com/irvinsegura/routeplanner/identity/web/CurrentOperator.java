package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.identity.OperatorClaims;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Who is making the request, read from the access token only.
 */
record CurrentOperator(UUID userId, UUID organizationId, OrganizationRole role) {

    static CurrentOperator of(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(OperatorClaims.ROLES);
        return new CurrentOperator(UUID.fromString(jwt.getSubject()), TenantContext.requireOrganizationId(),
                OrganizationRole.valueOf(roles.getFirst()));
    }
}
