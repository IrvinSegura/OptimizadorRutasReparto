package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class WeakPasswordException extends DomainException {

    public WeakPasswordException(String message) {
        super("WEAK_PASSWORD", message);
    }
}
