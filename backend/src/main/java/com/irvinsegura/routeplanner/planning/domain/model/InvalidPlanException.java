package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidPlanException extends DomainException {

    public InvalidPlanException(String message) {
        super("INVALID_PLAN", message);
    }
}
