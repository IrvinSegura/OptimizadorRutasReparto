package com.irvinsegura.routeplanner.planning.domain.model;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.TravelTimes;
import com.irvinsegura.routeplanner.planning.domain.solver.VehicleShift;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit;
import com.irvinsegura.routeplanner.planning.domain.solver.ZoneRule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a scenario's snapshot into the problem Timefold solves, and a solved problem back into the plan people see.
 * Place indexes are the depots first, in the snapshot's order, then the visits.
 */
public final class PlanAssembler {

    private PlanAssembler() {
    }

    /**
     * The places to ask travel times for, in index order.
     */
    public static List<double[]> places(ScenarioProblem problem) {
        List<double[]> places = new ArrayList<>();
        problem.depots().forEach(depot -> places.add(new double[] {depot.latitude(), depot.longitude()}));
        problem.visits().forEach(visit -> places.add(new double[] {visit.latitude(), visit.longitude()}));
        return places;
    }

    /**
     * @param seed a previous solution to start from, or null to start empty
     */
    public static RoutePlan toRoutePlan(ScenarioProblem problem, TravelTimes travel, WeightProfile profile,
            ScenarioSolution seed) {
        if (travel.size() != problem.depots().size() + problem.visits().size()) {
            throw new IllegalArgumentException("The travel times do not match the scenario's places");
        }
        long tolerance = profile.toleranceMinutes(problem.windowToleranceMinutes()) * 60L;
        Map<UUID, Integer> depotIndex = new HashMap<>();
        for (int i = 0; i < problem.depots().size(); i++) {
            depotIndex.put(problem.depots().get(i).id(), i);
        }
        List<Visit> visits = new ArrayList<>();
        Map<String, Visit> visitsById = new HashMap<>();
        for (int i = 0; i < problem.visits().size(); i++) {
            ProblemVisit source = problem.visits().get(i);
            long[][] windows = source.windows().stream()
                    .map(window -> new long[] {window.opens().toSecondOfDay(), window.closes().toSecondOfDay()})
                    .toArray(long[][]::new);
            Visit visit = new Visit(source.id(), problem.depots().size() + i, longs(source.delivery()),
                    longs(source.pickup()), windows, source.serviceSeconds(), Visit.Priority.valueOf(source.priority()),
                    source.requiredSkills(), tolerance);
            visit.setPreferredDriverId(source.preferredDriverId() == null ? null
                    : source.preferredDriverId().toString());
            if (source.preferredWindow() != null) {
                visit.setPreferredWindow(new long[] {source.preferredWindow().opens().toSecondOfDay(),
                        source.preferredWindow().closes().toSecondOfDay()});
            }
            visit.setZoneRules(source.zones().stream()
                    .map(zone -> new ZoneRule(zone.id().toString(), zone.blockedTypes(),
                            zone.from() == null ? 0 : zone.from().toSecondOfDay(),
                            zone.to() == null ? 0 : zone.to().toSecondOfDay()))
                    .toList());
            visits.add(visit);
            visitsById.put(visit.getId(), visit);
        }
        List<VehicleShift> shifts = new ArrayList<>();
        for (ProblemShift source : problem.shifts()) {
            int depot = depotIndex.get(source.depotId());
            int end = depotIndex.get(source.endDepotId());
            VehicleShift shift = new VehicleShift(source.vehicleId().toString(), depot, end,
                    source.starts().toSecondOfDay(), source.ends().toSecondOfDay(), source.maxWorkMinutes() * 60L,
                    longs(source.capacity()), source.skills(), source.fixedCostCents(), source.costPerKmCents(),
                    problem.costPerHourCents(), travel);
            shift.setDriverId(source.driverId() == null ? null : source.driverId().toString());
            shift.setVehicleType(source.vehicleType());
            shift.setCo2GramsPerKm(source.co2GramsPerKm());
            shifts.add(shift);
        }
        if (seed != null) {
            Map<String, VehicleShift> shiftsById = new HashMap<>();
            shifts.forEach(shift -> shiftsById.put(shift.getId(), shift));
            for (PlannedRoute route : seed.routes()) {
                VehicleShift shift = shiftsById.get(route.vehicleId().toString());
                if (shift == null) {
                    continue;
                }
                shift.setLocked(route.locked());
                for (PlannedStop stop : route.stops()) {
                    Visit visit = visitsById.get(stop.visitId());
                    if (visit == null || visit.getShift() != null) {
                        continue;
                    }
                    shift.getVisits().add(visit);
                    visit.setShift(shift);
                    if (stop.pinned()) {
                        visit.setPinnedShiftId(shift.getId());
                    }
                }
            }
        }
        return new RoutePlan(travel, shifts, visits, profile.weights());
    }

    /**
     * Reads the plan off a solved problem whose shadow variables are up to date.
     */
    public static ScenarioSolution toSolution(RoutePlan plan, ScenarioProblem problem, boolean finished) {
        Map<String, ProblemVisit> visits = new HashMap<>();
        problem.visits().forEach(visit -> visits.put(visit.id(), visit));
        List<PlannedRoute> routes = new ArrayList<>();
        int used = 0;
        int assignedOrders = 0;
        long distance = 0;
        long drive = 0;
        long work = 0;
        long wait = 0;
        int late = 0;
        long cost = 0;
        long co2 = 0;
        for (VehicleShift shift : plan.getShifts()) {
            List<PlannedStop> stops = new ArrayList<>();
            for (Visit visit : shift.getVisits()) {
                long arrival = visit.getArrivalTime() == null ? 0 : visit.getArrivalTime();
                long departure = visit.getDepartureTime() == null ? arrival : visit.getDepartureTime();
                boolean first = visit.isFirstOfRoute();
                long visitWait = first ? 0 : visit.getWaitSeconds();
                stops.add(new PlannedStop(visit.getId(), arrival, visit.serviceStartFor(arrival), departure, visitWait,
                        visit.getLateSeconds(), visit.getPinnedShiftId() != null));
                assignedOrders += visits.get(visit.getId()).orderIds().size();
                wait += visitWait;
                late += visit.getLateSeconds() > 0 ? 1 : 0;
            }
            long routeCost = shift.isUsed()
                    ? shift.distanceCostCents() + shift.timeCostCents() + shift.getFixedCostCents()
                    : 0;
            if (shift.isUsed()) {
                used++;
                distance += shift.distanceMeters();
                drive += shift.driveSeconds();
                work += shift.workSeconds();
                cost += routeCost;
                co2 += shift.co2Grams();
            }
            routes.add(new PlannedRoute(UUID.fromString(shift.getId()), shift.leaveTime(), shift.returnTime(),
                    shift.distanceMeters(), shift.driveSeconds(), shift.isUsed() ? shift.workSeconds() : 0, routeCost,
                    Arrays.stream(shift.peakLoad()).boxed().toList(), stops, shift.isLocked(),
                    shift.isUsed() ? shift.co2Grams() : 0));
        }
        List<String> unassigned = plan.getVisits().stream()
                .filter(visit -> visit.getShift() == null)
                .map(Visit::getId)
                .toList();
        int unassignedOrders = unassigned.stream().mapToInt(id -> visits.get(id).orderIds().size()).sum()
                + problem.skipped().size();
        HardMediumSoftScore score = plan.getScore() == null ? HardMediumSoftScore.ZERO : plan.getScore();
        return new ScenarioSolution(score.hardScore(), score.mediumScore(), score.softScore(), finished, routes,
                unassigned, new Kpis(used, plan.getShifts().size(), assignedOrders, unassignedOrders, distance, drive,
                        work, wait, late, cost, co2));
    }

    private static long[] longs(List<Long> values) {
        return values.stream().mapToLong(Long::longValue).toArray();
    }
}
