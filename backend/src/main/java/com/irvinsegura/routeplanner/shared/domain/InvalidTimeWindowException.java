package com.irvinsegura.routeplanner.shared.domain;

public class InvalidTimeWindowException extends DomainException {

    public InvalidTimeWindowException(String message) {
        super("INVALID_TIME_WINDOW", message);
    }
}
