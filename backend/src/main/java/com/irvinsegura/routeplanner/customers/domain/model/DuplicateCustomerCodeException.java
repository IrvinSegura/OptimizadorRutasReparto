package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

public class DuplicateCustomerCodeException extends ConflictException {

    public DuplicateCustomerCodeException(String code) {
        super("DUPLICATE_CUSTOMER_CODE", "Another customer already has the code " + code);
    }
}
