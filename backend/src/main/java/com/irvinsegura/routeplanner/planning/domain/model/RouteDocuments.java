package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The paper a driver takes on the road: the route sheet (stops in delivery order, with what to hand over and collect)
 * and the load manifest (what goes on the vehicle, in the reverse order, so the first stop's goods are by the door).
 * Both are read from a scenario's snapshot and plan, so they print what was planned even if the catalogs changed.
 */
public final class RouteDocuments {

    private RouteDocuments() {
    }

    public enum DocumentKind {
        ROUTE_SHEET,
        LOAD_MANIFEST
    }

    /**
     * What to print and how.
     *
     * @param kinds the documents of each route, in this order
     * @param dimensions the organization's capacity dimensions (WEIGHT, VOLUME, BOXES, PALLETS or UNITS), the order
     *        of every quantity, which is in base units (g, cm3, pcs)
     * @param generatedAt local time in the organization's time zone, printed on every page
     */
    public record DocumentRequest(
            String organizationName,
            Locale locale,
            String currency,
            LocalDate serviceDate,
            String scenarioName,
            boolean published,
            List<String> dimensions,
            LocalDateTime generatedAt,
            List<DocumentKind> kinds,
            List<RouteSheet> routes) {

        public DocumentRequest {
            dimensions = List.copyOf(dimensions);
            kinds = List.copyOf(kinds);
            routes = List.copyOf(routes);
            if (kinds.isEmpty() || routes.isEmpty()) {
                throw new IllegalArgumentException("Nothing to print");
            }
        }
    }

    /**
     * One vehicle's route. Times are seconds since local midnight of the service date.
     */
    public record RouteSheet(
            String vehicleName,
            String plate,
            String driverName,
            String depotName,
            long leavesAt,
            long returnsAt,
            long distanceMeters,
            long driveSeconds,
            List<Long> capacity,
            List<Long> peakLoad,
            List<SheetStop> stops) {

        public RouteSheet {
            capacity = List.copyOf(capacity);
            peakLoad = List.copyOf(peakLoad);
            stops = List.copyOf(stops);
        }

        /**
         * What leaves the depot on the vehicle: every stop's delivery added up.
         */
        public List<Long> totalDelivery() {
            return total(stops.stream().map(SheetStop::delivery).toList());
        }

        /**
         * What comes back: every stop's pickup added up.
         */
        public List<Long> totalPickup() {
            return total(stops.stream().map(SheetStop::pickup).toList());
        }

        public long amountDueCents() {
            return stops.stream().mapToLong(SheetStop::amountDueCents).sum();
        }

        public int orderCount() {
            return stops.stream().mapToInt(stop -> stop.orderRefs().size()).sum();
        }

        /**
         * The stops that take goods off the vehicle, in the order they go on it: the last delivery first, to the
         * back, and the first delivery last, by the door.
         */
        public List<SheetStop> loadingOrder() {
            return stops.reversed().stream().filter(SheetStop::delivers).toList();
        }

        public boolean collects() {
            return stops.stream().anyMatch(SheetStop::collects);
        }

        private List<Long> total(List<List<Long>> quantities) {
            long[] sum = new long[capacity.size()];
            for (List<Long> quantity : quantities) {
                for (int d = 0; d < Math.min(sum.length, quantity.size()); d++) {
                    sum[d] += quantity.get(d);
                }
            }
            return Arrays.stream(sum).boxed().toList();
        }
    }

    /**
     * A stop on the route.
     *
     * @param sequence 1 for the first stop
     * @param lateSeconds how late it arrives past its window and tolerance; 0 when on time
     */
    public record SheetStop(
            int sequence,
            long arrivesAt,
            long serviceStartsAt,
            long departsAt,
            long lateSeconds,
            List<TimeWindow> windows,
            String customerCode,
            String customerName,
            String address,
            String phone,
            String accessNotes,
            List<String> orderRefs,
            List<String> notes,
            List<Long> delivery,
            List<Long> pickup,
            long amountDueCents) {

        public SheetStop {
            windows = List.copyOf(windows);
            orderRefs = List.copyOf(orderRefs);
            notes = List.copyOf(notes);
            delivery = List.copyOf(delivery);
            pickup = List.copyOf(pickup);
        }

        public boolean delivers() {
            return delivery.stream().anyMatch(quantity -> quantity > 0);
        }

        public boolean collects() {
            return pickup.stream().anyMatch(quantity -> quantity > 0);
        }
    }

    /**
     * A printable file.
     */
    public record RenderedDocument(String fileName, String contentType, byte[] content) {
    }

    /**
     * The route of a vehicle in the scenario's plan.
     *
     * @throws RouteNotFoundException if the vehicle is not in the plan or has no stops
     */
    public static RouteSheet sheetOf(PlanningScenario scenario, UUID vehicleId) {
        ScenarioSolution solution = requireSolution(scenario);
        PlannedRoute route = solution.routes().stream()
                .filter(candidate -> candidate.vehicleId().equals(vehicleId) && !candidate.stops().isEmpty())
                .findFirst()
                .orElseThrow(RouteNotFoundException::new);
        return sheetOf(scenario, route);
    }

    /**
     * Every route that has stops, in the plan's order.
     */
    public static List<RouteSheet> sheetsOf(PlanningScenario scenario) {
        List<RouteSheet> sheets = requireSolution(scenario).routes().stream()
                .filter(route -> !route.stops().isEmpty())
                .map(route -> sheetOf(scenario, route))
                .toList();
        if (sheets.isEmpty()) {
            throw new PlanStateException("The plan has no routes to print");
        }
        return sheets;
    }

    private static ScenarioSolution requireSolution(PlanningScenario scenario) {
        if (scenario.solution() == null) {
            throw new PlanStateException("Optimize the scenario first");
        }
        return scenario.solution();
    }

    private static RouteSheet sheetOf(PlanningScenario scenario, PlannedRoute route) {
        ProblemShift shift = scenario.problem().shifts().stream()
                .filter(candidate -> candidate.vehicleId().equals(route.vehicleId()))
                .findFirst()
                .orElseThrow(RouteNotFoundException::new);
        Map<UUID, String> depotNames = new HashMap<>();
        scenario.problem().depots().forEach(depot -> depotNames.put(depot.id(), depot.name()));
        // Ending the day at another depot shows both: "CEDIS Apodaca → CEDIS Santa Catarina"
        String depotName = shift.returnDepotId() == null || depotNames.get(shift.returnDepotId()) == null
                ? depotNames.get(shift.depotId())
                : depotNames.get(shift.depotId()) + " → " + depotNames.get(shift.returnDepotId());
        Map<String, ProblemVisit> visits = new HashMap<>();
        scenario.problem().visits().forEach(visit -> visits.put(visit.id(), visit));
        List<SheetStop> stops = new ArrayList<>();
        for (PlannedStop stop : route.stops()) {
            ProblemVisit visit = visits.get(stop.visitId());
            stops.add(new SheetStop(stops.size() + 1, stop.arrivesAt(), stop.serviceStartsAt(), stop.departsAt(),
                    stop.lateSeconds(), visit.windows(), visit.customerCode(), visit.customerName(), visit.address(),
                    visit.phone(), visit.accessNotes(), visit.orderRefs(), visit.notes(), visit.delivery(),
                    visit.pickup(), visit.amountDueCents()));
        }
        return new RouteSheet(shift.vehicleName(), shift.plate(), shift.driverName(), depotName, route.leavesAt(),
                route.returnsAt(), route.distanceMeters(), route.driveSeconds(), shift.capacity(), route.peakLoad(),
                stops);
    }

    public static class RouteNotFoundException extends NotFoundException {

        public RouteNotFoundException() {
            super("PLAN_ROUTE_NOT_FOUND", "That vehicle has no route in this plan");
        }
    }
}
