package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.domain.solution.ProblemFactCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.ProblemFactProperty;
import ai.timefold.solver.core.api.score.HardSoftScore;
import java.util.List;

/**
 * The problem Timefold solves for a territory: which sales rep visits each store, and on which days of the four-week
 * cycle.
 */
@PlanningSolution
public class TerritorySolution {

    @ProblemFactCollectionProperty
    private List<TerritoryRep> reps;

    @PlanningEntityCollectionProperty
    private List<TerritoryPlace> places;

    @PlanningEntityCollectionProperty
    private List<TerritoryVisit> visits;

    @ProblemFactProperty
    private TerritoryLimits limits;

    @PlanningScore
    private HardSoftScore score;

    // For the solver's cloning
    TerritorySolution() {
    }

    public TerritorySolution(List<TerritoryRep> reps, List<TerritoryPlace> places, List<TerritoryVisit> visits,
            TerritoryLimits limits) {
        this.reps = reps;
        this.places = places;
        this.visits = visits;
        this.limits = limits;
    }

    public List<TerritoryRep> getReps() {
        return reps;
    }

    public List<TerritoryPlace> getPlaces() {
        return places;
    }

    public List<TerritoryVisit> getVisits() {
        return visits;
    }

    public TerritoryLimits getLimits() {
        return limits;
    }

    public HardSoftScore getScore() {
        return score;
    }

    public void setScore(HardSoftScore score) {
        this.score = score;
    }

    /**
     * @param maxVisitsPerDay the most stores a rep visits in a day
     */
    public record TerritoryLimits(int maxVisitsPerDay) {
    }
}
