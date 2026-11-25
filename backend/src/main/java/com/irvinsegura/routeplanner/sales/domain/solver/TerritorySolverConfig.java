package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.config.constructionheuristic.ConstructionHeuristicPhaseConfig;
import ai.timefold.solver.core.config.constructionheuristic.placer.QueuedEntityPlacerConfig;
import ai.timefold.solver.core.config.heuristic.selector.entity.EntitySelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.MoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.SwapMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import java.time.Duration;
import java.util.List;

/**
 * How Timefold solves a {@link TerritorySolution}: a construction heuristic that gives each store a rep and then each
 * visit a day, then a local search that
 * changes one store's rep or one visit's day, or swaps two of either, at a time. The phases and moves are listed by
 * entity class because Timefold cannot deduce them with two entity classes.
 */
public final class TerritorySolverConfig {

    private TerritorySolverConfig() {
    }

    /**
     * @param spentLimit the most it may run; it stops sooner once the best territory has not improved for a fifth of
     *        that, and at least 5 s
     */
    public static SolverConfig create(Duration spentLimit) {
        return new SolverConfig()
                .withSolutionClass(TerritorySolution.class)
                .withEntityClasses(TerritoryPlace.class, TerritoryVisit.class)
                .withConstraintProviderClass(TerritoryConstraintProvider.class)
                .withPhases(construct(TerritoryPlace.class), construct(TerritoryVisit.class), new LocalSearchPhaseConfig()
                        .withMoveSelectorConfig(new UnionMoveSelectorConfig(List.<MoveSelectorConfig>of(
                                change(TerritoryPlace.class), swap(TerritoryPlace.class),
                                change(TerritoryVisit.class), swap(TerritoryVisit.class)))))
                .withTerminationConfig(termination(spentLimit));
    }

    /** See {@link #create(Duration)}. */
    public static TerminationConfig termination(Duration spentLimit) {
        Duration floor = Duration.ofSeconds(5);
        Duration unimproved = spentLimit.dividedBy(5);
        if (unimproved.compareTo(floor) < 0) {
            unimproved = spentLimit.compareTo(floor) < 0 ? spentLimit : floor;
        }
        return new TerminationConfig().withSpentLimit(spentLimit).withUnimprovedSpentLimit(unimproved);
    }

    private static ConstructionHeuristicPhaseConfig construct(Class<?> entityClass) {
        return new ConstructionHeuristicPhaseConfig().withEntityPlacerConfig(new QueuedEntityPlacerConfig()
                .withEntitySelectorConfig(new EntitySelectorConfig(entityClass))
                .withMoveSelectorConfigList(List.of(change(entityClass))));
    }

    private static ChangeMoveSelectorConfig change(Class<?> entityClass) {
        return new ChangeMoveSelectorConfig().withEntitySelectorConfig(new EntitySelectorConfig(entityClass));
    }

    private static SwapMoveSelectorConfig swap(Class<?> entityClass) {
        return new SwapMoveSelectorConfig().withEntitySelectorConfig(new EntitySelectorConfig(entityClass));
    }
}
