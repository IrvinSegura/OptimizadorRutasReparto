package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

/**
 * The order is not in a state that allows the change, e.g. editing one already on a route.
 */
public class OrderStateException extends ConflictException {

    public OrderStateException(String message) {
        super("ORDER_STATE", message);
    }
}
