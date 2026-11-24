package com.irvinsegura.routeplanner.organizations.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidOrganizationException extends DomainException {

    public InvalidOrganizationException(String message) {
        super("INVALID_ORGANIZATION", message);
    }
}
