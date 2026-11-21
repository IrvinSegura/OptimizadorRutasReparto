package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidFleetException extends DomainException {

    public InvalidFleetException(String message) {
        super("INVALID_FLEET", message);
    }
}
