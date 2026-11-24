package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.VehicleShift;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Says in plain terms why orders were left out and which rules a plan breaks, from the solved problem itself: each
 * reason is checked against every vehicle, so "no vehicle can" really means none.
 */
public final class PlanExplainer {

    public enum UnassignedReason {
        /** The location has no trusted point on the map, so it never entered the plan. */
        LOCATION_NOT_CONFIRMED,
        /** No vehicle going out has everything the stop needs. */
        NO_VEHICLE_WITH_SKILLS,
        /** It lies in a zone closed all day to every type of vehicle going out. */
        NO_VEHICLE_ALLOWED_IN_ZONE,
        /** It does not fit in any suitable vehicle even empty. */
        LARGER_THAN_ANY_VEHICLE,
        /** No suitable vehicle can arrive before the store closes and still be back by the end of its shift. */
        UNREACHABLE_IN_TIME,
        /** Suitable vehicles could take it, but they are already full with other orders. */
        VEHICLES_FULL,
        /** Suitable vehicles could take it, but they run out of time with their other stops. */
        VEHICLES_OUT_OF_TIME
    }

    public enum ViolationKind {
        OVER_CAPACITY, LATE_ARRIVAL, PAST_SHIFT_END, WORKDAY_TOO_LONG, MISSING_SKILLS, MUST_DELIVER_LEFT_OUT,
        RESTRICTED_ZONE
    }

    /**
     * @param visitId null for an order that never entered the plan
     * @param missingSkills for {@code NO_VEHICLE_WITH_SKILLS}, what the stop needs that no vehicle has
     */
    public record UnassignedOrder(UUID orderId, String orderRef, String customerName, String visitId,
            UnassignedReason reason, Set<VehicleSkill> missingSkills) {
    }

    /**
     * A broken hard rule.
     *
     * @param vehicleId the route that breaks it, or null
     * @param visitId the stop that breaks it, or null
     * @param amount minutes late or over, thousandths of capacity over, or 1
     */
    public record Violation(ViolationKind kind, UUID vehicleId, String visitId, long amount) {
    }

    public record Explanation(List<UnassignedOrder> unassigned, List<Violation> violations) {
    }

    private PlanExplainer() {
    }

    /**
     * @param plan the solved problem with its shadow variables up to date
     */
    public static Explanation explain(RoutePlan plan, ScenarioProblem problem) {
        Map<String, ProblemVisit> visits = new HashMap<>();
        problem.visits().forEach(visit -> visits.put(visit.id(), visit));
        Map<String, ProblemShift> shifts = new HashMap<>();
        problem.shifts().forEach(shift -> shifts.put(shift.vehicleId().toString(), shift));

        List<UnassignedOrder> unassigned = new ArrayList<>();
        for (SkippedOrder skipped : problem.skipped()) {
            unassigned.add(new UnassignedOrder(skipped.orderId(), skipped.orderRef(), skipped.customerName(), null,
                    UnassignedReason.valueOf(skipped.reason()), Set.of()));
        }
        for (Visit visit : plan.getVisits()) {
            if (visit.getShift() != null) {
                continue;
            }
            ProblemVisit source = visits.get(visit.getId());
            UnassignedReason reason = reasonFor(visit, plan.getShifts());
            Set<VehicleSkill> missing = reason == UnassignedReason.NO_VEHICLE_WITH_SKILLS
                    ? missingSkills(visit, plan.getShifts())
                    : Set.of();
            for (int i = 0; i < source.orderIds().size(); i++) {
                unassigned.add(new UnassignedOrder(source.orderIds().get(i), source.orderRefs().get(i),
                        source.customerName(), visit.getId(), reason, missing));
            }
        }
        return new Explanation(unassigned, violations(plan));
    }

    static UnassignedReason reasonFor(Visit visit, List<VehicleShift> shifts) {
        List<VehicleShift> withSkills = shifts.stream()
                .filter(shift -> shift.getSkills().containsAll(visit.getRequiredSkills()))
                .toList();
        if (withSkills.isEmpty()) {
            return UnassignedReason.NO_VEHICLE_WITH_SKILLS;
        }
        List<VehicleShift> allowed = withSkills.stream().filter(shift -> allowedAllDay(visit, shift)).toList();
        if (allowed.isEmpty()) {
            return UnassignedReason.NO_VEHICLE_ALLOWED_IN_ZONE;
        }
        List<VehicleShift> bigEnough = allowed.stream().filter(shift -> fitsEmpty(visit, shift)).toList();
        if (bigEnough.isEmpty()) {
            return UnassignedReason.LARGER_THAN_ANY_VEHICLE;
        }
        List<VehicleShift> reachable = bigEnough.stream().filter(shift -> reachableAlone(visit, shift)).toList();
        if (reachable.isEmpty()) {
            return UnassignedReason.UNREACHABLE_IN_TIME;
        }
        boolean roomLeft = reachable.stream().anyMatch(shift -> fitsWithLoad(visit, shift));
        return roomLeft ? UnassignedReason.VEHICLES_OUT_OF_TIME : UnassignedReason.VEHICLES_FULL;
    }

    private static boolean allowedAllDay(Visit visit, VehicleShift shift) {
        return visit.getZoneRules().stream()
                .noneMatch(rule -> rule.from() == rule.to() && rule.blocks(shift.getVehicleType(), 0));
    }

    private static boolean fitsEmpty(Visit visit, VehicleShift shift) {
        for (int d = 0; d < shift.getCapacity().length; d++) {
            if (visit.getDelivery()[d] > shift.getCapacity()[d] || visit.getPickup()[d] > shift.getCapacity()[d]) {
                return false;
            }
        }
        return true;
    }

    private static boolean fitsWithLoad(Visit visit, VehicleShift shift) {
        long[] peak = shift.peakLoad();
        for (int d = 0; d < peak.length; d++) {
            long extra = Math.max(visit.getDelivery()[d], visit.getPickup()[d]);
            if (peak[d] + extra > shift.getCapacity()[d]) {
                return false;
            }
        }
        return true;
    }

    // Straight from the depot and straight back: if even that is too late, no order of stops helps
    private static boolean reachableAlone(Visit visit, VehicleShift shift) {
        long arrival = shift.getStartTime()
                + shift.travelSeconds(shift.getStartIndex(), visit.getLocationIndex(), shift.getStartTime());
        long[][] windows = visit.getWindows();
        if (windows.length > 0 && arrival > windows[windows.length - 1][1] + visit.getToleranceSeconds()) {
            return false;
        }
        long departure = visit.serviceStartFor(arrival) + visit.getServiceSeconds();
        long back = departure + shift.travelSeconds(visit.getLocationIndex(), shift.getEndIndex(), departure);
        long leave = Math.max(shift.getStartTime(), visit.serviceStartFor(arrival)
                - shift.travelSeconds(shift.getStartIndex(), visit.getLocationIndex(), shift.getStartTime()));
        return back <= shift.getEndTime() && back - leave <= shift.getMaxWorkSeconds();
    }

    private static Set<VehicleSkill> missingSkills(Visit visit, List<VehicleShift> shifts) {
        Set<VehicleSkill> missing = EnumSet.noneOf(VehicleSkill.class);
        missing.addAll(visit.getRequiredSkills());
        // What no single vehicle offers together with the rest is reported whole: the smallest set some vehicle lacks
        Set<VehicleSkill> best = null;
        for (VehicleShift shift : shifts) {
            Set<VehicleSkill> lacking = EnumSet.noneOf(VehicleSkill.class);
            lacking.addAll(visit.getRequiredSkills());
            lacking.removeAll(shift.getSkills());
            if (best == null || lacking.size() < best.size()) {
                best = lacking;
            }
        }
        return best == null ? missing : Set.copyOf(best);
    }

    /**
     * The hard rules the plan breaks, route by route and stop by stop.
     */
    public static List<Violation> violations(RoutePlan plan) {
        List<Violation> violations = new ArrayList<>();
        for (VehicleShift shift : plan.getShifts()) {
            UUID vehicleId = UUID.fromString(shift.getId());
            if (shift.capacityExcessPermille() > 0) {
                violations.add(new Violation(ViolationKind.OVER_CAPACITY, vehicleId, null,
                        shift.capacityExcessPermille()));
            }
            if (shift.isUsed() && shift.overtimeSeconds() > 0) {
                violations.add(new Violation(ViolationKind.PAST_SHIFT_END, vehicleId, null,
                        minutes(shift.overtimeSeconds())));
            }
            if (shift.isUsed() && shift.workdayExcessSeconds() > 0) {
                violations.add(new Violation(ViolationKind.WORKDAY_TOO_LONG, vehicleId, null,
                        minutes(shift.workdayExcessSeconds())));
            }
            for (Visit visit : shift.getVisits()) {
                if (visit.getLateSeconds() > 0) {
                    violations.add(new Violation(ViolationKind.LATE_ARRIVAL, vehicleId, visit.getId(),
                            minutes(visit.getLateSeconds())));
                }
                if (visit.isMissingSkills()) {
                    violations.add(new Violation(ViolationKind.MISSING_SKILLS, vehicleId, visit.getId(), 1));
                }
                if (visit.isInBlockedZone()) {
                    violations.add(new Violation(ViolationKind.RESTRICTED_ZONE, vehicleId, visit.getId(), 1));
                }
            }
        }
        plan.getVisits().stream()
                .filter(visit -> visit.getShift() == null && visit.getPriority() == Visit.Priority.MUST_DELIVER)
                .forEach(visit -> violations.add(new Violation(ViolationKind.MUST_DELIVER_LEFT_OUT, null,
                        visit.getId(), 1)));
        return violations;
    }

    private static long minutes(long seconds) {
        return -Math.floorDiv(-seconds, 60);
    }
}
