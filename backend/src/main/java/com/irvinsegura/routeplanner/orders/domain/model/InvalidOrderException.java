package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidOrderException extends DomainException {

    public InvalidOrderException(String message) {
        super("INVALID_ORDER", message);
    }
}
