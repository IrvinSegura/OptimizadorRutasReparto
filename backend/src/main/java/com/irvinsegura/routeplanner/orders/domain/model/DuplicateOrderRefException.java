package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

public class DuplicateOrderRefException extends ConflictException {

    public DuplicateOrderRefException(String ref) {
        super("DUPLICATE_ORDER_REF", "Another order already has the reference " + ref);
    }
}
