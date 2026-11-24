package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class UnknownLocationException extends DomainException {

    public UnknownLocationException(String message) {
        super("UNKNOWN_CUSTOMER_LOCATION", message);
    }
}
