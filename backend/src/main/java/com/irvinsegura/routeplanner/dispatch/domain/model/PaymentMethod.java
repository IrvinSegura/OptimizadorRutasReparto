package com.irvinsegura.routeplanner.dispatch.domain.model;

public enum PaymentMethod {
    CASH,
    TRANSFER,
    CARD,
    /** The customer pays later, on their account. */
    CREDIT
}
