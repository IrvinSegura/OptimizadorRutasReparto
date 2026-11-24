package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class PlanNotFoundException extends NotFoundException {

    public PlanNotFoundException() {
        super("PLAN_NOT_FOUND", "Planning scenario not found");
    }
}
