package com.irvinsegura.routeplanner.fleet.application;

import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.domain.model.Assignment;
import com.irvinsegura.routeplanner.fleet.domain.model.AvailabilityProposal;
import com.irvinsegura.routeplanner.fleet.domain.model.Depot;
import com.irvinsegura.routeplanner.fleet.domain.model.Driver;
import com.irvinsegura.routeplanner.fleet.domain.model.Vehicle;
import com.irvinsegura.routeplanner.fleet.domain.port.DeliveryZoneRepository;
import com.irvinsegura.routeplanner.fleet.domain.port.FleetRepository;
import com.irvinsegura.routeplanner.fleet.domain.port.ZoneRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FleetQueryService implements FleetQueries {

    private final FleetRepository fleet;
    private final ZoneRepository zones;
    private final DeliveryZoneRepository deliveryZones;

    FleetQueryService(FleetRepository fleet, ZoneRepository zones, DeliveryZoneRepository deliveryZones) {
        this.fleet = fleet;
        this.zones = zones;
        this.deliveryZones = deliveryZones;
    }

    /**
     * Vehicles without a driver, in maintenance or archived since the day was saved, and drivers whose license has
     * expired by the day, are left out: they cannot go.
     */
    @Override
    @Transactional(readOnly = true)
    public List<AvailableVehicle> availabilityFor(LocalDate date, UUID depotId) {
        List<Vehicle> vehicles = fleet.vehicles();
        List<Driver> drivers = fleet.drivers();
        List<Assignment> assignments = fleet.availability(date)
                .orElseGet(() -> AvailabilityProposal.propose(date, vehicles, drivers));
        Map<UUID, Vehicle> vehiclesById = vehicles.stream()
                .filter(Vehicle::active)
                .collect(Collectors.toMap(Vehicle::id, Function.identity()));
        Map<UUID, Driver> driversById = drivers.stream().collect(Collectors.toMap(Driver::id, Function.identity()));
        Map<UUID, DepotDetails> depots = fleet.depots().stream()
                .collect(Collectors.toMap(Depot::id, FleetQueryService::details));
        return assignments.stream()
                .filter(assignment -> assignment.driverId() != null)
                .filter(assignment -> vehiclesById.containsKey(assignment.vehicleId())
                        && driversById.containsKey(assignment.driverId()))
                // Saved before the license expired: the driver cannot go out that day anyway
                .filter(assignment -> driversById.get(assignment.driverId()).licenseValidOn(date))
                // Made a sales rep after the day was saved: reps never drive a delivery route
                .filter(assignment -> !driversById.get(assignment.driverId()).salesRep())
                .map(assignment -> {
                    Vehicle vehicle = vehiclesById.get(assignment.vehicleId());
                    Driver driver = driversById.get(assignment.driverId());
                    DepotDetails depot = depots.get(vehicle.depotId());
                    // A depot's plan takes the vehicles that load there, wherever they end the day
                    DepotDetails returnDepot = depots.get(vehicle.endDepotId());
                    if (depot == null || returnDepot == null || (depotId != null && !depotId.equals(depot.id()))) {
                        return null;
                    }
                    return new AvailableVehicle(vehicle.id(), vehicle.name(), vehicle.plate(), vehicle.type().name(),
                            depot, vehicle.capacity(), vehicle.skills(), vehicle.fixedCostCents(),
                            vehicle.costPerKmCents(), driver.id(), driver.fullName(), assignment.starts(),
                            assignment.ends(), driver.maxWorkMinutes(), vehicle.co2GramsPerKm(), returnDepot);
                })
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(AvailableVehicle::vehicleName))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DepotDetails> depot(UUID depotId) {
        return fleet.findDepot(depotId).map(FleetQueryService::details);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DepotDetails> activeDepots() {
        return fleet.depots().stream().map(FleetQueryService::details).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DriverDetails> driver(UUID driverId) {
        return fleet.findDriver(driverId)
                .map(driver -> new DriverDetails(driver.id(), driver.fullName(), driver.phone()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<SalesRep> salesReps() {
        Map<UUID, DepotDetails> depots = depotsById();
        return fleet.drivers().stream()
                .filter(Driver::salesRep)
                .map(driver -> rep(driver, depots))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SalesRep> salesRep(UUID driverId) {
        return fleet.findDriver(driverId).filter(Driver::salesRep).map(driver -> rep(driver, depotsById()));
    }

    private Map<UUID, DepotDetails> depotsById() {
        return fleet.depots().stream().collect(Collectors.toMap(Depot::id, FleetQueryService::details));
    }

    private static SalesRep rep(Driver driver, Map<UUID, DepotDetails> depots) {
        Map<java.time.DayOfWeek, WorkHours> shifts = new java.util.EnumMap<>(java.time.DayOfWeek.class);
        driver.shifts().forEach((day, shift) -> shifts.put(day, new WorkHours(shift.starts(), shift.ends())));
        DepotDetails home = driver.homeDepotId() == null ? null : depots.get(driver.homeDepotId());
        return new SalesRep(driver.id(), driver.fullName(), driver.phone(), home, shifts, driver.maxWorkMinutes());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<GeoPoint, List<ZoneRestriction>> restrictionsAt(Collection<GeoPoint> points) {
        Map<GeoPoint, List<ZoneRestriction>> restrictions = new java.util.LinkedHashMap<>();
        zones.containing(points).forEach((point, found) -> restrictions.put(point, found.stream()
                .map(zone -> new ZoneRestriction(zone.id(), zone.name(),
                        zone.blockedTypes().stream().map(Enum::name).collect(Collectors.toSet()),
                        zone.restrictedFrom(), zone.restrictedTo()))
                .toList()));
        return restrictions;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DeliveryZoneShape> deliveryZones() {
        return deliveryZones.all().stream()
                .map(zone -> new DeliveryZoneShape(zone.id(), zone.name(), zone.color(), zone.area()))
                .toList();
    }

    private static DepotDetails details(Depot depot) {
        return new DepotDetails(depot.id(), depot.name(), depot.address(), depot.point(), depot.loadingOpens(),
                depot.loadingCloses());
    }
}
