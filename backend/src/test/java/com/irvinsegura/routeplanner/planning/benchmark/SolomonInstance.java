package com.irvinsegura.routeplanner.planning.benchmark;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingConstraintProvider;
import com.irvinsegura.routeplanner.planning.domain.solver.TravelTimes;
import com.irvinsegura.routeplanner.planning.domain.solver.VehicleShift;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A Solomon VRPTW instance (100 customers, Euclidean distances, travel time equal to distance) and how it maps onto
 * the planner's own model, so the benchmark measures the same solver and rules the product uses.
 * <p>
 * The planner works in whole seconds and meters, so every Solomon unit becomes {@value #SCALE} of them, legs rounded
 * up; results are measured again in exact Solomon units. The objective follows the literature: fewest vehicles first (a fixed cost
 * larger than any route), then shortest total distance; waiting is free.
 *
 * @param customers the depot first, then the customers
 */
record SolomonInstance(String name, int vehicles, long capacity, List<Customer> customers) {

    static final long SCALE = 1_000;
    private static final long VEHICLE_COST = 1_000_000_000L;

    record Customer(int number, double x, double y, long demand, long ready, long due, long service) {

        double distanceTo(Customer other) {
            return Math.hypot(x - other.x, y - other.y);
        }
    }

    SolomonInstance {
        customers = List.copyOf(customers);
    }

    Customer depot() {
        return customers.getFirst();
    }

    /**
     * Reads the classic text format: the name, a VEHICLE section with the number and capacity, and a CUSTOMER table
     * whose first row is the depot.
     */
    static SolomonInstance parse(String text) {
        List<String> lines = text.lines().map(String::strip).toList();
        String name = lines.stream().filter(line -> !line.isEmpty()).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Empty instance"));
        int vehicles = -1;
        long capacity = -1;
        List<Customer> customers = new ArrayList<>();
        boolean inVehicles = false;
        for (String line : lines) {
            if (line.toUpperCase().startsWith("NUMBER")) {
                inVehicles = true;
                continue;
            }
            String[] fields = line.split("\\s+");
            if (inVehicles && fields.length == 2 && isNumber(fields[0])) {
                vehicles = Integer.parseInt(fields[0]);
                capacity = Long.parseLong(fields[1]);
                inVehicles = false;
            } else if (fields.length == 7 && isNumber(fields[0])) {
                customers.add(new Customer(Integer.parseInt(fields[0]), Double.parseDouble(fields[1]),
                        Double.parseDouble(fields[2]), Math.round(Double.parseDouble(fields[3])),
                        Math.round(Double.parseDouble(fields[4])), Math.round(Double.parseDouble(fields[5])),
                        Math.round(Double.parseDouble(fields[6]))));
            }
        }
        if (vehicles < 1 || customers.size() < 2) {
            throw new IllegalArgumentException("Not a Solomon instance: " + name);
        }
        return new SolomonInstance(name, vehicles, capacity, customers);
    }

    /**
     * The instance as the planner sees it: one depot at index 0, every vehicle from the depot's opening to its
     * closing, and a single delivery dimension.
     */
    RoutePlan toRoutePlan() {
        return toRoutePlan(WeightProfile.BALANCED);
    }

    /** The same under one of the product's weight profiles; waiting stays free, as in the literature. */
    RoutePlan toRoutePlan(WeightProfile profile) {
        int size = customers.size();
        long[][] times = new long[size][size];
        for (int from = 0; from < size; from++) {
            for (int to = 0; to < size; to++) {
                // Rounded up, so a plan on time for the planner is on time in exact units too
                times[from][to] = (long) Math.ceil(customers.get(from).distanceTo(customers.get(to)) * SCALE);
            }
        }
        TravelTimes travel = new TravelTimes(times, times);
        List<Visit> visits = new ArrayList<>();
        for (int i = 1; i < size; i++) {
            Customer customer = customers.get(i);
            visits.add(new Visit(String.valueOf(customer.number()), i,
                    new long[] {customer.demand()}, new long[] {0},
                    new long[][] {{customer.ready() * SCALE, customer.due() * SCALE}}, customer.service() * SCALE,
                    Visit.Priority.NORMAL, Set.of(), 0));
        }
        long closes = depot().due() * SCALE;
        List<VehicleShift> shifts = new ArrayList<>();
        for (int v = 0; v < vehicles; v++) {
            // A cost per km of 1,000 cents makes the soft score the distance in thousandths of a Solomon unit
            shifts.add(new VehicleShift("vehicle-" + v, 0, 0, depot().ready() * SCALE, closes, closes,
                    new long[] {capacity}, Set.of(), VEHICLE_COST, 1_000, 0, travel));
        }
        return new RoutePlan(travel, shifts, visits, profile.weightsOver(
                Map.of(RoutingConstraintProvider.WAITING_TIME, HardMediumSoftScore.ZERO)));
    }

    /**
     * A solved plan measured in exact Solomon units, independent of the rounding the planner works with.
     */
    Measure measure(RoutePlan solved) {
        int used = 0;
        double distance = 0;
        int late = 0;
        int overCapacity = 0;
        for (VehicleShift shift : solved.getShifts()) {
            if (shift.getVisits().isEmpty()) {
                continue;
            }
            used++;
            Customer at = depot();
            double clock = depot().ready();
            long load = 0;
            for (Visit visit : shift.getVisits()) {
                Customer next = customers.get(visit.getLocationIndex());
                double leg = at.distanceTo(next);
                distance += leg;
                double arrival = clock + leg;
                if (arrival > next.due() + 1e-6) {
                    late++;
                }
                clock = Math.max(arrival, next.ready()) + next.service();
                load += next.demand();
                at = next;
            }
            distance += at.distanceTo(depot());
            if (clock + at.distanceTo(depot()) > depot().due() + 1e-6) {
                late++;
            }
            if (load > capacity) {
                overCapacity++;
            }
        }
        int unassigned = (int) solved.getVisits().stream().filter(visit -> visit.getShift() == null).count();
        return new Measure(used, distance, late == 0 && overCapacity == 0 && unassigned == 0, unassigned);
    }

    /**
     * @param feasible every customer served, on time and within capacity, checked without rounding
     */
    record Measure(int vehicles, double distance, boolean feasible, int unassigned) {
    }

    private static boolean isNumber(String text) {
        return !text.isEmpty() && text.chars().allMatch(c -> Character.isDigit(c) || c == '.');
    }
}
