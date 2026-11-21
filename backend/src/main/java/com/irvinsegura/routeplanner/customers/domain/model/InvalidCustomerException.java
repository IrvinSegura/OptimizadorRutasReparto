package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidCustomerException extends DomainException {

    public InvalidCustomerException(String message) {
        super("INVALID_CUSTOMER", message);
    }
}
