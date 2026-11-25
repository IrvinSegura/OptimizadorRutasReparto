package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import java.math.RoundingMode;

/**
 * The rules of a good plan. Hard rules can never be broken in a published plan; medium counts orders left out, so
 * leaving one out always costs more than any amount of driving; soft is money and time.
 * <p>
 * Numbering follows docs/optimization.md. Default soft weights are in cents, like the costs, so a preference weighs
 * against money; weight profiles move them.
 */
public class RoutingConstraintProvider implements ConstraintProvider {

    public static final String VEHICLE_CAPACITY = "vehicle-capacity";
    public static final String TIME_WINDOW = "time-window";
    public static final String SHIFT_END = "shift-end";
    public static final String MAX_WORKDAY = "max-workday";
    public static final String REQUIRED_SKILLS = "required-skills";
    public static final String PINNED_STOP = "pinned-stop";
    public static final String MUST_DELIVER_UNASSIGNED = "must-deliver-unassigned";
    public static final String UNASSIGNED = "unassigned";
    public static final String DISTANCE_COST = "distance-cost";
    public static final String TIME_COST = "time-cost";
    public static final String VEHICLE_FIXED_COST = "vehicle-fixed-cost";
    public static final String WAITING_TIME = "waiting-time";
    public static final String RESTRICTED_ZONE = "restricted-zone";
    public static final String WORKLOAD_BALANCE = "workload-balance";
    public static final String PREFERRED_DRIVER = "preferred-driver";
    public static final String PREFERRED_WINDOW = "preferred-window";
    public static final String ROUTE_SPREAD = "route-spread";
    public static final String EMISSIONS = "emissions";

    @Override
    public Constraint[] defineConstraints(ConstraintFactory factory) {
        return new Constraint[] {
                vehicleCapacity(factory),
                timeWindow(factory),
                shiftEnd(factory),
                maxWorkday(factory),
                requiredSkills(factory),
                restrictedZone(factory),
                pinnedStop(factory),
                mustDeliverUnassigned(factory),
                unassigned(factory),
                distanceCost(factory),
                timeCost(factory),
                vehicleFixedCost(factory),
                waitingTime(factory),
                workloadBalance(factory),
                preferredDriver(factory),
                preferredWindow(factory),
                routeSpread(factory),
                emissions(factory)
        };
    }

    // 1. Thousandths of capacity over, at the fullest point of the route
    Constraint vehicleCapacity(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(shift -> shift.capacityExcessPermille() > 0)
                .penalize(HardMediumSoftScore.ONE_HARD, VehicleShift::capacityExcessPermille)
                .asConstraint(VEHICLE_CAPACITY);
    }

    // 2. Minutes late after the last window closed, beyond the organization's tolerance
    Constraint timeWindow(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(visit -> visit.getLateSeconds() > 0)
                .penalize(HardMediumSoftScore.ONE_HARD, visit -> minutes(visit.getLateSeconds()))
                .asConstraint(TIME_WINDOW);
    }

    // 3. Minutes back at the depot after the shift ends
    Constraint shiftEnd(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(shift -> shift.overtimeSeconds() > 0)
                .penalize(HardMediumSoftScore.ONE_HARD, shift -> minutes(shift.overtimeSeconds()))
                .asConstraint(SHIFT_END);
    }

    // 4. Minutes over the driver's longest workday, from leaving the depot to returning
    Constraint maxWorkday(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(shift -> shift.workdayExcessSeconds() > 0)
                .penalize(HardMediumSoftScore.ONE_HARD, shift -> minutes(shift.workdayExcessSeconds()))
                .asConstraint(MAX_WORKDAY);
    }

    // 5. Visits needing something the vehicle lacks: refrigeration, a liftgate, a small vehicle
    Constraint requiredSkills(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(Visit::isMissingSkills)
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint(REQUIRED_SKILLS);
    }

    // 6. Visits in a zone the vehicle's type may not enter at the hour it arrives
    Constraint restrictedZone(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(Visit::isInBlockedZone)
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint(RESTRICTED_ZONE);
    }

    // A stop a person fixed to a vehicle stays on it: weighs more than any rule the optimizer could fix by moving it
    Constraint pinnedStop(ConstraintFactory factory) {
        return factory.forEachIncludingUnassigned(Visit.class)
                .filter(Visit::isAwayFromItsPin)
                .penalize(HardMediumSoftScore.ofHard(1_000))
                .asConstraint(PINNED_STOP);
    }

    // 7. Orders that must go out today and have no route
    Constraint mustDeliverUnassigned(ConstraintFactory factory) {
        return factory.forEachIncludingUnassigned(Visit.class)
                .filter(visit -> visit.getShift() == null && visit.getPriority() == Visit.Priority.MUST_DELIVER)
                .penalize(HardMediumSoftScore.ONE_HARD)
                .asConstraint(MUST_DELIVER_UNASSIGNED);
    }

    // 8. Orders left out, weighed by priority
    Constraint unassigned(ConstraintFactory factory) {
        return factory.forEachIncludingUnassigned(Visit.class)
                .filter(visit -> visit.getShift() == null && visit.getPriority() != Visit.Priority.MUST_DELIVER)
                .penalize(HardMediumSoftScore.ONE_MEDIUM, Visit::unassignedWeight)
                .asConstraint(UNASSIGNED);
    }

    // 9a. Kilometers at the vehicle's cost per km, in cents
    Constraint distanceCost(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(VehicleShift::isUsed)
                .penalize(HardMediumSoftScore.ONE_SOFT, VehicleShift::distanceCostCents)
                .asConstraint(DISTANCE_COST);
    }

    // 9b. The driver's hours at the organization's cost per hour, in cents
    Constraint timeCost(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(VehicleShift::isUsed)
                .penalize(HardMediumSoftScore.ONE_SOFT, VehicleShift::timeCostCents)
                .asConstraint(TIME_COST);
    }

    // 10. The cost of taking a vehicle out at all
    Constraint vehicleFixedCost(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(VehicleShift::isUsed)
                .penalize(HardMediumSoftScore.ONE_SOFT, VehicleShift::getFixedCostCents)
                .asConstraint(VEHICLE_FIXED_COST);
    }

    // 11. Minutes waiting for a store to open. The first stop is left out: the truck simply leaves later
    Constraint waitingTime(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(visit -> !visit.isFirstOfRoute() && visit.getWaitSeconds() > 0)
                .penalize(HardMediumSoftScore.ofSoft(10), visit -> minutes(visit.getWaitSeconds()))
                .asConstraint(WAITING_TIME);
    }

    // 12. How unevenly the day's work falls on the drivers who go out, in minutes of unfairness
    Constraint workloadBalance(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(VehicleShift::isUsed)
                .groupBy(ConstraintCollectors.loadBalance(shift -> shift, VehicleShift::workMinutes))
                .filter(balance -> balance.unfairness().signum() > 0)
                .penalize(HardMediumSoftScore.ofSoft(20),
                        balance -> balance.unfairness().setScale(0, RoundingMode.HALF_UP).longValue())
                .asConstraint(WORKLOAD_BALANCE);
    }

    // 13. Visits not made by the customer's usual driver while that driver works the day
    Constraint preferredDriver(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(Visit::isAwayFromPreferredDriver)
                .penalize(HardMediumSoftScore.ofSoft(2_000))
                .asConstraint(PREFERRED_DRIVER);
    }

    // 14. Minutes outside the hours the customer would rather receive, within the ones it accepts
    Constraint preferredWindow(ConstraintFactory factory) {
        return factory.forEach(Visit.class)
                .filter(visit -> visit.getPreferredWindowDeviationSeconds() > 0)
                .penalize(HardMediumSoftScore.ofSoft(50), visit -> minutes(visit.getPreferredWindowDeviationSeconds()))
                .asConstraint(PREFERRED_WINDOW);
    }

    // 10b. Visits spread over more vehicles than needed: makes emptying a short route pay off stop by stop. Off unless
    // a profile asks for fewer vehicles, since it takes trucks out by adding kilometers
    Constraint routeSpread(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(shift -> shift.spreadCostCents() > 0)
                .penalize(HardMediumSoftScore.ZERO, VehicleShift::spreadCostCents)
                .asConstraint(ROUTE_SPREAD);
    }

    // 15. Grams of CO2 the routes give off. Off unless a profile asks for lower emissions: the money of the kilometers
    // already counts, and this only adds what a dirtier vehicle costs the air
    Constraint emissions(ConstraintFactory factory) {
        return factory.forEach(VehicleShift.class)
                .filter(shift -> shift.isUsed() && shift.getCo2GramsPerKm() > 0)
                .penalize(HardMediumSoftScore.ZERO, VehicleShift::co2Grams)
                .asConstraint(EMISSIONS);
    }

    static long minutes(long seconds) {
        return VehicleShift.ceilDiv(seconds, 60);
    }
}
