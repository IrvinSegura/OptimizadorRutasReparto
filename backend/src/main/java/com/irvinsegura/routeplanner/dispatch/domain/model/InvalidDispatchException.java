package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidDispatchException extends DomainException {

    public InvalidDispatchException(String message) {
        super("INVALID_DISPATCH", message);
    }
}
