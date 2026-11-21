package com.irvinsegura.routeplanner.fleet.application;

import com.irvinsegura.routeplanner.fleet.application.FleetViews.ArchivedView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.AssignmentView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.AvailabilityView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.DepotView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.DriverView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.VehicleView;
import com.irvinsegura.routeplanner.fleet.domain.model.ArchivedItem;
import com.irvinsegura.routeplanner.fleet.domain.model.Assignment;
import com.irvinsegura.routeplanner.fleet.domain.model.AvailabilityProposal;
import com.irvinsegura.routeplanner.fleet.domain.model.Catalog;
import com.irvinsegura.routeplanner.fleet.domain.model.Depot;
import com.irvinsegura.routeplanner.fleet.domain.model.Driver;
import com.irvinsegura.routeplanner.fleet.domain.model.DuplicatePlateException;
import com.irvinsegura.routeplanner.fleet.domain.model.FleetItemNotFoundException;
import com.irvinsegura.routeplanner.fleet.domain.model.FuelType;
import com.irvinsegura.routeplanner.fleet.domain.model.InvalidFleetException;
import com.irvinsegura.routeplanner.fleet.domain.model.LicenseExpiredException;
import com.irvinsegura.routeplanner.fleet.domain.model.Shift;
import com.irvinsegura.routeplanner.fleet.domain.model.Vehicle;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleStatus;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.model.WorkRole;
import com.irvinsegura.routeplanner.fleet.domain.port.FleetRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Depots, vehicles, drivers and the day's availability of the bound organization.
 */
@Service
public class FleetService {

    private final FleetRepository fleet;
    private final Organizations organizations;
    private final Clock clock;

    FleetService(FleetRepository fleet, Organizations organizations, Clock clock) {
        this.fleet = fleet;
        this.organizations = organizations;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DepotView> depots() {
        return fleet.depots().stream().map(DepotView::of).toList();
    }

    @Transactional
    public DepotView createDepot(DepotCommand command) {
        Depot depot = command.toDepot(Ids.newId());
        fleet.insertDepot(depot);
        return DepotView.of(depot);
    }

    @Transactional
    public DepotView updateDepot(UUID id, DepotCommand command) {
        ownDepot(id);
        Depot depot = command.toDepot(id);
        fleet.updateDepot(depot);
        return DepotView.of(depot);
    }

    /**
     * A depot with vehicles stays: move them first, so no vehicle is left without a place to start from or to end
     * its day at.
     */
    @Transactional
    public void archiveDepot(UUID id) {
        ownDepot(id);
        if (fleet.vehicles().stream().anyMatch(vehicle -> vehicle.uses(id))) {
            throw new InvalidFleetException("The depot still has vehicles; move or archive them first");
        }
        fleet.archiveDepot(id, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<VehicleView> vehicles() {
        return fleet.vehicles().stream().map(VehicleView::of).toList();
    }

    @Transactional
    public VehicleView createVehicle(VehicleCommand command) {
        Vehicle vehicle = command.toVehicle(Ids.newId());
        checkVehicle(vehicle);
        fleet.insertVehicle(vehicle);
        return VehicleView.of(vehicle);
    }

    @Transactional
    public VehicleView updateVehicle(UUID id, VehicleCommand command) {
        ownVehicle(id);
        Vehicle vehicle = command.toVehicle(id);
        checkVehicle(vehicle);
        fleet.updateVehicle(vehicle);
        return VehicleView.of(vehicle);
    }

    /**
     * Drivers who usually took it lose it as their usual vehicle; past plans keep it.
     */
    @Transactional
    public void archiveVehicle(UUID id) {
        ownVehicle(id);
        fleet.drivers().stream()
                .filter(driver -> id.equals(driver.defaultVehicleId()))
                .forEach(driver -> fleet.updateDriver(driver.withoutDefaultVehicle()));
        fleet.archiveVehicle(id, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<DriverView> drivers() {
        LocalDate today = today();
        return fleet.drivers().stream().map(driver -> DriverView.of(driver, today)).toList();
    }

    @Transactional
    public DriverView createDriver(DriverCommand command) {
        Driver driver = command.toDriver(Ids.newId());
        checkLicense(driver);
        checkDefaultVehicle(driver);
        checkHomeDepot(driver);
        fleet.insertDriver(driver);
        return DriverView.of(driver, today());
    }

    @Transactional
    public DriverView updateDriver(UUID id, DriverCommand command) {
        ownDriver(id);
        Driver driver = command.toDriver(id);
        checkLicense(driver);
        checkDefaultVehicle(driver);
        checkHomeDepot(driver);
        fleet.updateDriver(driver);
        return DriverView.of(driver, today());
    }

    /**
     * Dispatchers adjust shifts week by week without touching the rest of the driver.
     */
    @Transactional
    public DriverView replaceShifts(UUID id, Map<DayOfWeek, Shift> shifts) {
        Driver current = ownDriver(id);
        Driver driver = current.withShifts(shifts);
        fleet.updateDriver(driver);
        return DriverView.of(driver, today());
    }

    @Transactional
    public void archiveDriver(UUID id) {
        ownDriver(id);
        fleet.archiveDriver(id, clock.instant());
    }

    /** The most an archive list shows. */
    public static final int MAX_ARCHIVED = 200;

    @Transactional(readOnly = true)
    public List<ArchivedView> archived() {
        return fleet.archived(MAX_ARCHIVED).stream().map(ArchivedView::of).toList();
    }

    /**
     * Brings an archived depot, vehicle or driver back as it was. A vehicle waits for its depot, and for its plate
     * while an active vehicle has it.
     */
    @Transactional
    public void restore(Catalog catalog, UUID id) {
        ArchivedItem item = fleet.findArchived(catalog, id)
                .orElseThrow(() -> new FleetItemNotFoundException(catalog.name()));
        if (item.depotArchived()) {
            throw new InvalidFleetException("The vehicle's depot is archived; bring the depot back first");
        }
        if (item.plateTaken()) {
            throw new DuplicatePlateException(item.detail());
        }
        fleet.restore(catalog, id);
    }

    /**
     * The day as saved, or the proposal from the drivers' shifts if nobody saved it yet.
     */
    @Transactional(readOnly = true)
    public AvailabilityView availability(LocalDate date) {
        List<Vehicle> vehicles = fleet.vehicles();
        List<Driver> drivers = fleet.drivers();
        var saved = fleet.availability(date);
        List<Assignment> assignments = saved.orElseGet(() -> AvailabilityProposal.propose(date, vehicles, drivers));
        return view(date, saved.isPresent(), assignments, vehicles, drivers);
    }

    /**
     * Replaces the day's availability: which vehicles go out, with whom and when.
     */
    @Transactional
    public AvailabilityView saveAvailability(LocalDate date, List<Assignment> assignments) {
        if (date.isBefore(today())) {
            throw new InvalidFleetException("Past days cannot change");
        }
        Map<UUID, Vehicle> vehicles = byId(fleet.vehicles(), Vehicle::id);
        Map<UUID, Driver> drivers = byId(fleet.drivers(), Driver::id);
        Set<UUID> seenVehicles = new HashSet<>();
        Set<UUID> seenDrivers = new HashSet<>();
        for (Assignment assignment : assignments) {
            Vehicle vehicle = vehicles.get(assignment.vehicleId());
            if (vehicle == null) {
                throw new FleetItemNotFoundException("VEHICLE");
            }
            if (!vehicle.active()) {
                throw new InvalidFleetException("%s is in maintenance".formatted(vehicle.name()));
            }
            if (!seenVehicles.add(vehicle.id())) {
                throw new InvalidFleetException("%s appears twice".formatted(vehicle.name()));
            }
            if (assignment.driverId() != null) {
                Driver driver = drivers.get(assignment.driverId());
                if (driver == null) {
                    throw new FleetItemNotFoundException("DRIVER");
                }
                if (driver.salesRep()) {
                    throw new InvalidFleetException("%s is a sales rep and takes no truck".formatted(driver.fullName()));
                }
                if (!seenDrivers.add(driver.id())) {
                    throw new InvalidFleetException("%s drives two vehicles".formatted(driver.fullName()));
                }
                if (!driver.licenseValidOn(date)) {
                    throw new LicenseExpiredException(driver.fullName(), driver.licenseExpiresOn());
                }
            }
        }
        fleet.replaceAvailability(date, assignments);
        return view(date, true, assignments, List.copyOf(vehicles.values()), List.copyOf(drivers.values()));
    }

    private AvailabilityView view(LocalDate date, boolean saved, List<Assignment> assignments, List<Vehicle> vehicles,
            List<Driver> drivers) {
        Map<UUID, Vehicle> vehiclesById = byId(vehicles, Vehicle::id);
        Map<UUID, Driver> driversById = byId(drivers, Driver::id);
        List<AssignmentView> views = assignments.stream()
                .filter(assignment -> vehiclesById.containsKey(assignment.vehicleId()))
                .map(assignment -> {
                    Vehicle vehicle = vehiclesById.get(assignment.vehicleId());
                    Driver driver = assignment.driverId() == null ? null : driversById.get(assignment.driverId());
                    return new AssignmentView(vehicle.id(), vehicle.name(), vehicle.plate(), vehicle.depotId(),
                            driver == null ? null : driver.id(), driver == null ? null : driver.fullName(),
                            assignment.starts(), assignment.ends(), assignment.notes());
                })
                .sorted(java.util.Comparator.comparing(AssignmentView::vehicleName))
                .toList();
        return new AvailabilityView(date, saved, views);
    }

    private void checkVehicle(Vehicle vehicle) {
        ownDepot(vehicle.depotId());
        if (vehicle.returnDepotId() != null) {
            ownDepot(vehicle.returnDepotId());
        }
        int dimensions = organizations.operatingSettings(TenantContext.requireOrganizationId()).dimensionCount();
        if (vehicle.capacity().size() != dimensions) {
            throw new InvalidFleetException("Give one capacity per dimension of the organization (%d)"
                    .formatted(dimensions));
        }
        fleet.findVehicleByPlate(vehicle.plate())
                .filter(other -> !other.id().equals(vehicle.id()))
                .ifPresent(other -> {
                    throw new DuplicatePlateException(vehicle.plate());
                });
    }

    // Saving a driver with a license already expired would let them be planned; renewing it is the fix
    private void checkLicense(Driver driver) {
        if (!driver.licenseValidOn(today())) {
            throw new LicenseExpiredException(driver.fullName(), driver.licenseExpiresOn());
        }
    }

    private void checkHomeDepot(Driver driver) {
        if (driver.homeDepotId() != null) {
            ownDepot(driver.homeDepotId());
        }
    }

    private void checkDefaultVehicle(Driver driver) {
        if (driver.defaultVehicleId() != null) {
            ownVehicle(driver.defaultVehicleId());
        }
    }

    private Depot ownDepot(UUID id) {
        return fleet.findDepot(id).orElseThrow(() -> new FleetItemNotFoundException("DEPOT"));
    }

    private Vehicle ownVehicle(UUID id) {
        return fleet.findVehicle(id).orElseThrow(() -> new FleetItemNotFoundException("VEHICLE"));
    }

    private Driver ownDriver(UUID id) {
        return fleet.findDriver(id).orElseThrow(() -> new FleetItemNotFoundException("DRIVER"));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(
                organizations.operatingSettings(TenantContext.requireOrganizationId()).timeZone()));
    }

    private static <T> Map<UUID, T> byId(List<T> items, Function<T, UUID> id) {
        return items.stream().collect(Collectors.toMap(id, Function.identity()));
    }

    public record DepotCommand(String name, String address, double latitude, double longitude,
            LocalTime loadingOpens, LocalTime loadingCloses) {

        Depot toDepot(UUID id) {
            return new Depot(id, name, address, new GeoPoint(latitude, longitude), loadingOpens, loadingCloses);
        }
    }

    public record VehicleCommand(String name, String plate, VehicleType type, List<Long> capacity,
            Set<VehicleSkill> skills, UUID depotId, Long fixedCostCents, Long costPerKmCents, VehicleStatus status,
            FuelType fuelType, BigDecimal fuelPer100Km, UUID returnDepotId) {

        Vehicle toVehicle(UUID id) {
            return new Vehicle(id, name, plate == null ? null : plate.replaceAll("\\s+", "").toUpperCase(Locale.ROOT),
                    type, capacity == null ? List.of() : capacity, skills == null ? Set.of() : skills, depotId,
                    fixedCostCents, costPerKmCents, status == null ? VehicleStatus.ACTIVE : status, fuelType,
                    fuelPer100Km, returnDepotId);
        }
    }

    /**
     * @param role null for a driver
     * @param homeDepotId where a sales rep starts the day; ignored for drivers
     */
    public record DriverCommand(String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
            UUID defaultVehicleId, Integer maxWorkMinutes, Map<DayOfWeek, Shift> shifts, WorkRole role,
            UUID homeDepotId) {

        /** A driver. */
        public DriverCommand(String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
                UUID defaultVehicleId, Integer maxWorkMinutes, Map<DayOfWeek, Shift> shifts) {
            this(fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId, maxWorkMinutes, shifts, null,
                    null);
        }

        Driver toDriver(UUID id) {
            WorkRole workRole = role == null ? WorkRole.DRIVER : role;
            // A driver takes a truck on the road and needs a license; a rep may visit on foot
            if (workRole == WorkRole.DRIVER && (licenseNumber == null || licenseNumber.isBlank()
                    || licenseExpiresOn == null)) {
                throw new InvalidFleetException("A driver needs their license number and when it expires");
            }
            return new Driver(id, fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId,
                    maxWorkMinutes == null ? Driver.DEFAULT_MAX_WORK_MINUTES : maxWorkMinutes, shifts, workRole,
                    homeDepotId);
        }
    }
}
