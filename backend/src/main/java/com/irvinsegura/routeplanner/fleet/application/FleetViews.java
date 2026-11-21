package com.irvinsegura.routeplanner.fleet.application;

import com.irvinsegura.routeplanner.fleet.domain.model.ArchivedItem;
import com.irvinsegura.routeplanner.fleet.domain.model.Catalog;
import com.irvinsegura.routeplanner.fleet.domain.model.Depot;
import com.irvinsegura.routeplanner.fleet.domain.model.Driver;
import com.irvinsegura.routeplanner.fleet.domain.model.FuelType;
import com.irvinsegura.routeplanner.fleet.domain.model.Shift;
import com.irvinsegura.routeplanner.fleet.domain.model.Vehicle;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleStatus;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.model.WorkRole;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * What the panel shows about the fleet.
 */
public final class FleetViews {

    private FleetViews() {
    }

    public record DepotView(UUID id, String name, String address, double latitude, double longitude,
            LocalTime loadingOpens, LocalTime loadingCloses) {

        static DepotView of(Depot depot) {
            return new DepotView(depot.id(), depot.name(), depot.address(), depot.point().latitude(),
                    depot.point().longitude(), depot.loadingOpens(), depot.loadingCloses());
        }
    }

    /**
     * @param capacity per capacity dimension of the organization, in base units (g, cm3, pieces)
     */
    public record VehicleView(UUID id, String name, String plate, VehicleType type, List<Long> capacity,
            Set<VehicleSkill> skills, UUID depotId, Long fixedCostCents, Long costPerKmCents, VehicleStatus status,
            FuelType fuelType, BigDecimal fuelPer100Km, long co2GramsPerKm, UUID returnDepotId) {

        static VehicleView of(Vehicle vehicle) {
            return new VehicleView(vehicle.id(), vehicle.name(), vehicle.plate(), vehicle.type(), vehicle.capacity(),
                    new TreeSet<>(vehicle.skills()), vehicle.depotId(), vehicle.fixedCostCents(),
                    vehicle.costPerKmCents(), vehicle.status(), vehicle.fuelType(), vehicle.fuelPer100Km(),
                    vehicle.co2GramsPerKm(), vehicle.returnDepotId());
        }
    }

    /**
     * @param licenseExpiresSoon the license expires within 30 days, or already did
     * @param role DRIVER or SALES_REP
     * @param homeDepotId where a sales rep starts the day; null for drivers
     */
    public record DriverView(UUID id, String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
            boolean licenseExpiresSoon, UUID defaultVehicleId, int maxWorkMinutes, Map<DayOfWeek, Shift> shifts,
            WorkRole role, UUID homeDepotId) {

        static DriverView of(Driver driver, LocalDate today) {
            boolean expiresSoon = driver.licenseExpiresOn() != null
                    && !driver.licenseExpiresOn().isAfter(today.plusDays(30));
            return new DriverView(driver.id(), driver.fullName(), driver.phone(), driver.licenseNumber(),
                    driver.licenseExpiresOn(), expiresSoon, driver.defaultVehicleId(), driver.maxWorkMinutes(),
                    new TreeMap<>(driver.shifts()), driver.role(), driver.homeDepotId());
        }
    }

    /**
     * @param saved whether a person saved this day; false means it is the proposal from the drivers' shifts
     */
    /**
     * @param blocker why it cannot come back yet: DEPOT_ARCHIVED or PLATE_TAKEN; null when it can
     */
    public record ArchivedView(Catalog catalog, UUID id, String name, String detail, java.time.Instant archivedAt,
            String blocker) {

        static ArchivedView of(ArchivedItem item) {
            return new ArchivedView(item.catalog(), item.id(), item.name(), item.detail(), item.archivedAt(),
                    item.depotArchived() ? "DEPOT_ARCHIVED" : item.plateTaken() ? "PLATE_TAKEN" : null);
        }
    }

    public record AvailabilityView(LocalDate date, boolean saved, List<AssignmentView> assignments) {
    }

    /**
     * @param driverId null for a vehicle without a driver: it is not planned
     */
    public record AssignmentView(UUID vehicleId, String vehicleName, String plate, UUID depotId, UUID driverId,
            String driverName, LocalTime starts, LocalTime ends, String notes) {
    }
}
