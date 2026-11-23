package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidEmailException extends DomainException {

    public InvalidEmailException() {
        super("INVALID_EMAIL", "Not a valid email address");
    }
}
