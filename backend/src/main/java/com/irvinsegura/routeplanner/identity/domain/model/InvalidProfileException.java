package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidProfileException extends DomainException {

    public InvalidProfileException(String message) {
        super("INVALID_PROFILE", message);
    }
}
