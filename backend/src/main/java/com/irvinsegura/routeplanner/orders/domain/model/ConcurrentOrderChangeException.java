package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

/**
 * Someone else changed the order since it was read; reload it and try again.
 */
public class ConcurrentOrderChangeException extends ConflictException {

    public ConcurrentOrderChangeException() {
        super("ORDER_CHANGED", "Someone else changed this order; reload it and try again");
    }
}
