package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class OrderNotFoundException extends NotFoundException {

    public OrderNotFoundException() {
        super("ORDER_NOT_FOUND", "Order not found");
    }
}
