package com.irvinsegura.routeplanner.planning.domain.model;

import java.util.List;

/**
 * The orders and vehicles of a scenario as they were when it was created.
 *
 * @param dimensions the organization's capacity dimensions, the order of every quantity
 * @param skipped orders of the day that cannot be planned, with the reason
 */
public record ScenarioProblem(
        List<String> dimensions,
        int windowToleranceMinutes,
        long costPerHourCents,
        List<ProblemDepot> depots,
        List<ProblemShift> shifts,
        List<ProblemVisit> visits,
        List<SkippedOrder> skipped) {

    public ScenarioProblem {
        dimensions = List.copyOf(dimensions);
        depots = List.copyOf(depots);
        shifts = List.copyOf(shifts);
        visits = List.copyOf(visits);
        skipped = List.copyOf(skipped);
    }
}
