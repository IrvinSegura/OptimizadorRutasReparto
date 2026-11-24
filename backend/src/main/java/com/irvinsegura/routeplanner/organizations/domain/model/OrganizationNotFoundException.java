package com.irvinsegura.routeplanner.organizations.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class OrganizationNotFoundException extends NotFoundException {

    public OrganizationNotFoundException() {
        super("ORGANIZATION_NOT_FOUND", "The organization does not exist");
    }
}
