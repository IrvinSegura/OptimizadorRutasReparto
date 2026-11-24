package com.irvinsegura.routeplanner.planning.domain.model;

import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.DISTANCE_COST;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.EMISSIONS;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.PREFERRED_WINDOW;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.ROUTE_SPREAD;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.VEHICLE_FIXED_COST;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.WAITING_TIME;
import static com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider.WORKLOAD_BALANCE;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import java.util.HashMap;
import java.util.Map;

/**
 * What the dispatcher asks the optimizer to favor, without touching the rules: only soft weights change, so a plan
 * never breaks a hard rule or leaves an order out to save money.
 */
public enum WeightProfile {
    /** The weights as defined: money and time as they cost. */
    BALANCED(Map.of(), false),
    /**
     * Each vehicle taken out weighs three times its fixed cost, and the push to empty short routes is on: fewer trucks,
     * at the cost of some kilometers.
     */
    FEWER_VEHICLES(Map.of(VEHICLE_FIXED_COST, HardMediumSoftScore.ofSoft(3),
            ROUTE_SPREAD, HardMediumSoftScore.ofSoft(3)), false),
    /** Each kilometer weighs three times its cost, and even days matter less. */
    FEWER_KILOMETERS(Map.of(DISTANCE_COST, HardMediumSoftScore.ofSoft(3),
            WORKLOAD_BALANCE, HardMediumSoftScore.ofSoft(5)), false),
    /** No tolerance after a window closes; waiting at a door and missing the preferred hours weigh more. */
    STRICT_PUNCTUALITY(Map.of(WAITING_TIME, HardMediumSoftScore.ofSoft(30),
            PREFERRED_WINDOW, HardMediumSoftScore.ofSoft(300)), true),
    /** The drivers' days come out alike, even if it costs some kilometers. */
    EVEN_WORKDAYS(Map.of(WORKLOAD_BALANCE, HardMediumSoftScore.ofSoft(300)), false),
    /**
     * Each gram of CO2 weighs two cents on top of the money: the kilometers go to the vehicles that burn less (an
     * electric van before a diesel truck) and the routes get shorter. Even days matter less, as with fewer kilometers.
     */
    LOWER_EMISSIONS(Map.of(EMISSIONS, HardMediumSoftScore.ofSoft(2),
            WORKLOAD_BALANCE, HardMediumSoftScore.ofSoft(5)), false);

    private final Map<String, HardMediumSoftScore> overrides;
    private final boolean noTolerance;

    WeightProfile(Map<String, HardMediumSoftScore> overrides, boolean noTolerance) {
        this.overrides = overrides;
        this.noTolerance = noTolerance;
    }

    public ConstraintWeightOverrides<HardMediumSoftScore> weights() {
        return ConstraintWeightOverrides.of(overrides);
    }

    /** These weights over others, such as a benchmark's own. */
    public ConstraintWeightOverrides<HardMediumSoftScore> weightsOver(Map<String, HardMediumSoftScore> base) {
        Map<String, HardMediumSoftScore> merged = new HashMap<>(base);
        merged.putAll(overrides);
        return ConstraintWeightOverrides.of(merged);
    }

    /** The tolerance after a window closes under this profile. */
    public int toleranceMinutes(int organizationTolerance) {
        return noTolerance ? 0 : organizationTolerance;
    }
}
