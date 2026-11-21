package com.irvinsegura.routeplanner.fleet.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * @param maxWorkMinutes the longest workday allowed, from leaving the depot to returning
 * @param shifts the days the driver works and the hours
 * @param role a driver, or a sales rep who shares the shifts, the phone and the PIN but takes orders
 * @param homeDepotId where a sales rep starts and ends the day; null for drivers, who start where their vehicle
 *        loads
 */
public record Driver(UUID id, String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
        UUID defaultVehicleId, int maxWorkMinutes, Map<DayOfWeek, Shift> shifts, WorkRole role,
        UUID homeDepotId) {

    public static final int DEFAULT_MAX_WORK_MINUTES = 9 * 60;

    public Driver {
        fullName = Fields.required(fullName, 120, "driver name");
        phone = Fields.optional(phone, 25, "phone");
        licenseNumber = Fields.optional(licenseNumber, 30, "license number");
        if (maxWorkMinutes < 60 || maxWorkMinutes > 16 * 60) {
            throw new InvalidFleetException("The maximum workday must be between 1 and 16 hours");
        }
        Map<DayOfWeek, Shift> copy = new EnumMap<>(DayOfWeek.class);
        if (shifts != null) {
            copy.putAll(shifts);
        }
        shifts = Map.copyOf(copy);
        role = role == null ? WorkRole.DRIVER : role;
        if (role == WorkRole.SALES_REP && defaultVehicleId != null) {
            throw new InvalidFleetException("A sales rep has no truck of their own");
        }
        // Only reps start from a depot of their own; a driver's day starts where the vehicle loads
        if (role == WorkRole.DRIVER) {
            homeDepotId = null;
        }
    }

    /** A driver who starts where their vehicle loads. */
    public Driver(UUID id, String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
            UUID defaultVehicleId, int maxWorkMinutes, Map<DayOfWeek, Shift> shifts) {
        this(id, fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId, maxWorkMinutes, shifts,
                WorkRole.DRIVER, null);
    }

    public boolean salesRep() {
        return role == WorkRole.SALES_REP;
    }

    public Driver withShifts(Map<DayOfWeek, Shift> shifts) {
        return new Driver(id, fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId, maxWorkMinutes,
                shifts, role, homeDepotId);
    }

    public Driver withoutDefaultVehicle() {
        return new Driver(id, fullName, phone, licenseNumber, licenseExpiresOn, null, maxWorkMinutes, shifts,
                role, homeDepotId);
    }

    /** Whether the driver may drive that day: a license that expired before it does not count. */
    public boolean licenseValidOn(LocalDate date) {
        return licenseExpiresOn == null || !licenseExpiresOn.isBefore(date);
    }
}
