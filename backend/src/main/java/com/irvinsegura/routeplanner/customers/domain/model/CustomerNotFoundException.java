package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class CustomerNotFoundException extends NotFoundException {

    public CustomerNotFoundException() {
        super("CUSTOMER_NOT_FOUND", "Customer not found");
    }
}
