package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;

public class PlanStateException extends ConflictException {

    public PlanStateException(String message) {
        super("PLAN_STATE", message);
    }

    public PlanStateException(String code, String message) {
        super(code, message);
    }
}
