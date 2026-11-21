package com.irvinsegura.routeplanner.dispatch.domain.model;

public enum FailureReason {
    CUSTOMER_CLOSED,
    CUSTOMER_ABSENT,
    ORDER_REJECTED,
    NO_PAYMENT,
    WRONG_ADDRESS,
    NO_ACCESS,
    OUT_OF_TIME,
    VEHICLE_PROBLEM,
    OTHER
}
