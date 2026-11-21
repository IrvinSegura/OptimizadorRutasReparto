package com.irvinsegura.routeplanner.fleet.domain.model;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Suggests the day's availability from the drivers' shifts: each driver on shift takes their usual vehicle if it is
 * active and free, the rest take the remaining active vehicles in name order. Vehicles nobody drives stay home.
 */
public final class AvailabilityProposal {

    private AvailabilityProposal() {
    }

    public static List<Assignment> propose(LocalDate date, List<Vehicle> vehicles, List<Driver> drivers) {
        List<Vehicle> active = vehicles.stream()
                .filter(Vehicle::active)
                .sorted(Comparator.comparing(Vehicle::name))
                .toList();
        List<Driver> onShift = drivers.stream()
                // Sales reps take orders on foot or in their own car: they never take a truck
                .filter(driver -> !driver.salesRep())
                .filter(driver -> driver.shifts().containsKey(date.getDayOfWeek()))
                // An expired license keeps the driver home: proposing them would plan an illegal route
                .filter(driver -> driver.licenseValidOn(date))
                .sorted(Comparator.comparing(Driver::fullName))
                .toList();
        Set<UUID> taken = new HashSet<>();
        List<Assignment> assignments = new ArrayList<>();
        Deque<Driver> withoutVehicle = new ArrayDeque<>();
        for (Driver driver : onShift) {
            boolean usualFree = driver.defaultVehicleId() != null
                    && active.stream().anyMatch(vehicle -> vehicle.id().equals(driver.defaultVehicleId()))
                    && taken.add(driver.defaultVehicleId());
            if (usualFree) {
                assignments.add(assignment(driver.defaultVehicleId(), driver, date));
            } else {
                withoutVehicle.add(driver);
            }
        }
        for (Vehicle vehicle : active) {
            if (withoutVehicle.isEmpty()) {
                break;
            }
            if (taken.add(vehicle.id())) {
                assignments.add(assignment(vehicle.id(), withoutVehicle.poll(), date));
            }
        }
        return assignments;
    }

    private static Assignment assignment(UUID vehicleId, Driver driver, LocalDate date) {
        Shift shift = driver.shifts().get(date.getDayOfWeek());
        return new Assignment(vehicleId, driver.id(), shift.starts(), shift.ends(), null);
    }
}
