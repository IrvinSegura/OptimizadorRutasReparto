package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ForbiddenException;

public class OrganizationAccessDeniedException extends ForbiddenException {

    public OrganizationAccessDeniedException() {
        super("ORGANIZATION_ACCESS_DENIED", "You are not a member of this organization");
    }
}
