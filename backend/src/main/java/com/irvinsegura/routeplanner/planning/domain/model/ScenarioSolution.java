package com.irvinsegura.routeplanner.planning.domain.model;

import java.util.List;

/**
 * The best plan found.
 *
 * @param finished whether the optimizer stopped; false while it is still improving
 */
public record ScenarioSolution(
        long hardScore,
        long mediumScore,
        long softScore,
        boolean finished,
        List<PlannedRoute> routes,
        List<String> unassignedVisitIds,
        Kpis kpis) {

    public ScenarioSolution {
        routes = List.copyOf(routes);
        unassignedVisitIds = List.copyOf(unassignedVisitIds);
    }

    public String score() {
        return "%dhard/%dmedium/%dsoft".formatted(hardScore, mediumScore, softScore);
    }
}
