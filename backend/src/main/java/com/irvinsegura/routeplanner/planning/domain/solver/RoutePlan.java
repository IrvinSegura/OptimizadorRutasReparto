package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.domain.solution.ProblemFactProperty;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import java.util.List;

/**
 * The problem Timefold solves: which vehicle makes each visit and in what order.
 */
@PlanningSolution
public class RoutePlan {

    @ProblemFactProperty
    private TravelTimes travel;

    @PlanningEntityCollectionProperty
    private List<VehicleShift> shifts;

    @PlanningEntityCollectionProperty
    @ValueRangeProvider
    private List<Visit> visits;

    private ConstraintWeightOverrides<HardMediumSoftScore> weights;

    @PlanningScore
    private HardMediumSoftScore score;

    // For the solver's cloning
    RoutePlan() {
    }

    public RoutePlan(TravelTimes travel, List<VehicleShift> shifts, List<Visit> visits,
            ConstraintWeightOverrides<HardMediumSoftScore> weights) {
        this.travel = travel;
        this.shifts = shifts;
        this.visits = visits;
        this.weights = weights;
        shifts.forEach(shift -> shift.setPlanVisits(visits.size()));
    }

    public TravelTimes getTravel() {
        return travel;
    }

    public List<VehicleShift> getShifts() {
        return shifts;
    }

    public List<Visit> getVisits() {
        return visits;
    }

    public ConstraintWeightOverrides<HardMediumSoftScore> getWeights() {
        return weights;
    }

    public void setWeights(ConstraintWeightOverrides<HardMediumSoftScore> weights) {
        this.weights = weights;
    }

    public HardMediumSoftScore getScore() {
        return score;
    }

    public void setScore(HardMediumSoftScore score) {
        this.score = score;
    }
}
