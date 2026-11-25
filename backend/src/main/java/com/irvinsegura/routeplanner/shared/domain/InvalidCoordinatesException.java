package com.irvinsegura.routeplanner.shared.domain;

public class InvalidCoordinatesException extends DomainException {

    public InvalidCoordinatesException() {
        super("INVALID_COORDINATES", "Latitude must be between -90 and 90 and longitude between -180 and 180");
    }
}
