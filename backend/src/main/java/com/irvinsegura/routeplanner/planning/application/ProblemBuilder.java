package com.irvinsegura.routeplanner.planning.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.fleet.FleetQueries.AvailableVehicle;
import com.irvinsegura.routeplanner.fleet.FleetQueries.DepotDetails;
import com.irvinsegura.routeplanner.fleet.FleetQueries.ZoneRestriction;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.PlannableOrder;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.ExecutionSnapshotProvider;
import com.irvinsegura.routeplanner.planning.domain.model.InvalidPlanException;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemDepot;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemShift;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemVisit;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemZone;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.SkippedOrder;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes the snapshot a scenario plans: the vehicles that go out that day and the orders still to plan, with where and
 * when each location receives. Orders of the same location and hours become a single stop.
 */
@Component
class ProblemBuilder {

    static final String LOCATION_NOT_CONFIRMED = "LOCATION_NOT_CONFIRMED";

    private static final List<String> PRIORITIES = List.of("NORMAL", "HIGH", "MUST_DELIVER");

    private final Organizations organizations;
    private final FleetQueries fleet;
    private final OrderQueries orders;
    private final CustomerQueries customers;
    private final ExecutionSnapshotProvider execution;
    private final ScenarioRepository scenarios;

    ProblemBuilder(Organizations organizations, FleetQueries fleet, OrderQueries orders, CustomerQueries customers,
            ExecutionSnapshotProvider execution, ScenarioRepository scenarios) {
        this.organizations = organizations;
        this.fleet = fleet;
        this.orders = orders;
        this.customers = customers;
        this.execution = execution;
        this.scenarios = scenarios;
    }

    /**
     * Vehicles that already went out on a route of the day are left out: what they carry is on its way, and their
     * orders are in transit, so neither is planned again.
     *
     * @param depotId only that depot's vehicles; null for every depot. Orders have no depot, so all of the day's
     *        orders are offered either way, except to a depot those another depot's published plan carries.
     */
    @Transactional(readOnly = true)
    ScenarioProblem build(LocalDate date, UUID depotId) {
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        if (depotId != null && fleet.depot(depotId).isEmpty()) {
            throw new InvalidPlanException("Unknown depot");
        }
        Set<UUID> onTheStreet = execution.vehiclesOnTheStreet(date);
        List<AvailableVehicle> vehicles = fleet.availabilityFor(date, depotId).stream()
                .filter(vehicle -> !onTheStreet.contains(vehicle.vehicleId()))
                .toList();
        Map<UUID, ProblemDepot> depots = new LinkedHashMap<>();
        List<ProblemShift> shifts = new ArrayList<>();
        for (AvailableVehicle vehicle : vehicles) {
            DepotDetails depot = vehicle.depot();
            DepotDetails returnDepot = vehicle.returnDepot();
            for (DepotDetails used : List.of(depot, returnDepot)) {
                depots.computeIfAbsent(used.id(), id -> new ProblemDepot(id, used.name(), used.point().latitude(),
                        used.point().longitude()));
            }
            shifts.add(new ProblemShift(vehicle.vehicleId(), vehicle.vehicleName(), vehicle.plate(),
                    vehicle.driverId(), vehicle.driverName(), depot.id(), vehicle.starts(), vehicle.ends(),
                    vehicle.maxWorkMinutes(), vehicle.capacity(), vehicle.skills(),
                    vehicle.fixedCostCents() == null ? settings.vehicleFixedCostCents() : vehicle.fixedCostCents(),
                    vehicle.costPerKmCents() == null ? settings.costPerKmCents() : vehicle.costPerKmCents(),
                    vehicle.type(), vehicle.co2GramsPerKm(),
                    returnDepot.id().equals(depot.id()) ? null : returnDepot.id()));
        }

        List<PlannableOrder> dayOrders = orders.plannableOn(date);
        if (depotId != null) {
            // A plan for all depots takes every order back when published, a depot's plan only what is still free
            Set<UUID> elsewhere = new HashSet<>();
            scenarios.findPublishedOn(date).stream()
                    .filter(other -> other.depotId() != null && !other.depotId().equals(depotId))
                    .forEach(other -> elsewhere.addAll(PlanningService.assignedOrderIds(other)));
            dayOrders = dayOrders.stream().filter(order -> !elsewhere.contains(order.orderId())).toList();
        }
        Map<UUID, LocationDetails> locations = customers.locations(
                dayOrders.stream().map(PlannableOrder::locationId).distinct().toList());
        int dimensions = settings.dimensionCount();
        Map<String, StopDraft> stops = new LinkedHashMap<>();
        List<SkippedOrder> skipped = new ArrayList<>();
        for (PlannableOrder order : dayOrders) {
            LocationDetails location = locations.get(order.locationId());
            if (location == null || location.point() == null || !location.confirmed()) {
                skipped.add(new SkippedOrder(order.orderId(), order.externalRef(),
                        location == null ? null : location.customerName(), LOCATION_NOT_CONFIRMED));
                continue;
            }
            List<TimeWindow> windows = order.window() != null
                    ? List.of(order.window())
                    : location.windowsOn(date.getDayOfWeek());
            stops.computeIfAbsent(location.locationId() + "|" + windows,
                            key -> new StopDraft(location, windows, dimensions))
                    .add(order);
        }
        Set<UUID> workingDrivers = new HashSet<>();
        vehicles.forEach(vehicle -> workingDrivers.add(vehicle.driverId()));
        Map<GeoPoint, List<ZoneRestriction>> zones = fleet.restrictionsAt(
                stops.values().stream().map(stop -> stop.location.point()).distinct().toList());
        List<ProblemVisit> visits = stops.values().stream()
                .map(stop -> stop.toVisit(workingDrivers, zones.getOrDefault(stop.location.point(), List.of())))
                .toList();
        return new ScenarioProblem(settings.capacityDimensions(), settings.windowToleranceMinutes(),
                settings.costPerHourCents(), List.copyOf(depots.values()), shifts, visits, skipped);
    }

    /**
     * The orders of one stop as they are added up.
     */
    private static final class StopDraft {

        private final LocationDetails location;
        private final List<TimeWindow> windows;
        private final long[] delivery;
        private final long[] pickup;
        private final List<UUID> orderIds = new ArrayList<>();
        private final List<String> orderRefs = new ArrayList<>();
        private final Set<VehicleSkill> skills = EnumSet.noneOf(VehicleSkill.class);
        private final List<String> notes = new ArrayList<>();
        private long amountDueCents;
        private int priority;

        StopDraft(LocationDetails location, List<TimeWindow> windows, int dimensions) {
            this.location = location;
            this.windows = windows;
            this.delivery = new long[dimensions];
            this.pickup = new long[dimensions];
            skills.addAll(location.requiredSkills());
        }

        void add(PlannableOrder order) {
            orderIds.add(order.orderId());
            orderRefs.add(order.externalRef());
            addTo(delivery, order.demand());
            addTo(pickup, order.pickup());
            skills.addAll(order.requiredSkills());
            if (order.amountDueCents() != null) {
                amountDueCents += order.amountDueCents();
            }
            if (order.notes() != null && !order.notes().isBlank()) {
                notes.add(order.externalRef() + ": " + order.notes().strip());
            }
            priority = Math.max(priority, Math.max(0, PRIORITIES.indexOf(order.priority())));
        }

        /**
         * @param workingDrivers a preferred driver who is off that day is no wish worth keeping
         */
        ProblemVisit toVisit(Set<UUID> workingDrivers, List<ZoneRestriction> restrictions) {
            // The first order's id names the stop: stable while the order stays on it
            return new ProblemVisit(orderIds.getFirst().toString(), orderIds, orderRefs, location.locationId(),
                    location.customerCode(), location.customerName(), location.address(),
                    location.point().latitude(), location.point().longitude(), windows, location.serviceSeconds(),
                    boxed(delivery), boxed(pickup), PRIORITIES.get(priority), skills, location.phone(),
                    location.accessNotes(), amountDueCents, notes,
                    workingDrivers.contains(location.preferredDriverId()) ? location.preferredDriverId() : null,
                    location.preferredWindow(),
                    restrictions.stream()
                            .map(zone -> new ProblemZone(zone.zoneId(), zone.name(), zone.blockedVehicleTypes(),
                                    zone.from(), zone.to()))
                            .toList());
        }

        private static void addTo(long[] total, List<Long> quantities) {
            for (int i = 0; i < Math.min(total.length, quantities.size()); i++) {
                total[i] += quantities.get(i);
            }
        }

        private static List<Long> boxed(long[] values) {
            return Arrays.stream(values).boxed().toList();
        }
    }
}
