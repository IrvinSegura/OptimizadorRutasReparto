package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.config.constructionheuristic.ConstructionHeuristicPhaseConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import java.time.Duration;

/**
 * How Timefold solves a {@link RoutePlan}: the default construction heuristic, then Timefold's default local search
 * for list variables (move, swap and reverse visits or runs of visits, 2-opt, late acceptance). A tuned mix that adds
 * ruin and recreate shortened routes on the loose-window families but used more vehicles overall on the Solomon
 * instances, and vehicles come first, so the default stays (see {@code benchmarks/results/solomon.md}).
 */
public final class RoutingSolverConfig {

    private RoutingSolverConfig() {
    }

    /**
     * @param spentLimit the most it may run
     * @param unimprovedLimit stop sooner once the best plan has not improved for this long
     */
    public static SolverConfig create(Duration spentLimit, Duration unimprovedLimit) {
        return new SolverConfig()
                .withSolutionClass(RoutePlan.class)
                .withEntityClasses(VehicleShift.class, Visit.class)
                .withConstraintProviderClass(RoutingConstraintProvider.class)
                .withPhases(new ConstructionHeuristicPhaseConfig(), new LocalSearchPhaseConfig())
                .withTerminationConfig(termination(spentLimit, unimprovedLimit));
    }

    public static TerminationConfig termination(Duration spentLimit, Duration unimprovedLimit) {
        return new TerminationConfig()
                .withSpentLimit(spentLimit)
                .withUnimprovedSpentLimit(unimprovedLimit.compareTo(spentLimit) < 0 ? unimprovedLimit : spentLimit);
    }
}
