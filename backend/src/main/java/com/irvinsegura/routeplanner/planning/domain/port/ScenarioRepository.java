package com.irvinsegura.routeplanner.planning.domain.port;

import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioSolution;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Planning scenarios of the bound organization.
 */
public interface ScenarioRepository {

    /**
     * @throws com.irvinsegura.routeplanner.planning.domain.model.PlanStateException if it would be a second
     *         scenario being optimized, or a second published plan for the day and depot
     */
    void insert(PlanningScenario scenario);

    /**
     * Saves the scenario, its snapshot included, if nobody changed it since it was read, and raises its version.
     *
     * @return false if its version moved meanwhile
     * @throws com.irvinsegura.routeplanner.planning.domain.model.PlanStateException like {@link #insert}
     */
    boolean update(PlanningScenario scenario);

    /**
     * Keeps a better plan found while optimizing, without touching the version: people may still stop the scenario.
     *
     * @return false if it is no longer being optimized
     */
    boolean saveProgress(UUID id, ScenarioSolution solution);

    /**
     * The optimizer stopped: keeps its last plan and makes the scenario a draft again.
     *
     * @param solution null keeps the plan already saved
     * @return false if it was not being optimized
     */
    boolean finishSolving(UUID id, ScenarioSolution solution);

    Optional<PlanningScenario> findById(UUID id);

    /**
     * Keeps other publications of the organization's day waiting until this transaction ends: two plans published at
     * once (one for all depots, one for a depot) would each miss the other.
     */
    void lockDay(LocalDate date);

    /** The scenario's version alone, to tell whether something derived from it is still current. */
    Optional<Long> versionOf(UUID id);

    /**
     * The published plan of a day for a depot; a null depot is the plan for every depot.
     */
    Optional<PlanningScenario> findPublished(LocalDate date, UUID depotId);

    /**
     * Every published plan of a day: one for all depots, or one per depot.
     */
    List<PlanningScenario> findPublishedOn(LocalDate date);

    /**
     * Scenarios of a day, newest first, archived ones left out.
     */
    List<PlanningScenario> findByDate(LocalDate date);
}
