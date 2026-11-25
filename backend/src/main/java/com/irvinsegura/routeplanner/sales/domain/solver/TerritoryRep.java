package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import java.time.DayOfWeek;
import java.util.Set;

/**
 * A sales rep the stores can be given to.
 *
 * @param homeLatitude with {@code homeLongitude}, where the rep starts the day; NaN when unknown
 */
public record TerritoryRep(@PlanningId String id, Set<DayOfWeek> workingDays, double homeLatitude,
        double homeLongitude) {

    public TerritoryRep {
        workingDays = Set.copyOf(workingDays);
    }

    public boolean worksOn(DayOfWeek day) {
        return workingDays.contains(day);
    }

    public boolean hasHome() {
        return !Double.isNaN(homeLatitude);
    }

    @Override
    public String toString() {
        return id;
    }
}
