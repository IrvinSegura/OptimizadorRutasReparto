package com.irvinsegura.routeplanner.fleet.web;

import com.irvinsegura.routeplanner.fleet.application.FleetService.DepotCommand;
import com.irvinsegura.routeplanner.fleet.application.FleetService.DriverCommand;
import com.irvinsegura.routeplanner.fleet.application.FleetService.VehicleCommand;
import com.irvinsegura.routeplanner.fleet.application.FleetService;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.ArchivedView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.AvailabilityView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.DepotView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.DriverView;
import com.irvinsegura.routeplanner.fleet.application.FleetViews.VehicleView;
import com.irvinsegura.routeplanner.fleet.domain.model.Assignment;
import com.irvinsegura.routeplanner.fleet.domain.model.Catalog;
import com.irvinsegura.routeplanner.fleet.domain.model.FuelType;
import com.irvinsegura.routeplanner.fleet.domain.model.Shift;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleStatus;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.model.WorkRole;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Fleet")
@SecurityRequirement(name = "bearerAuth")
class FleetController {

    private final FleetService fleet;

    FleetController(FleetService fleet) {
        this.fleet = fleet;
    }

    @GetMapping("/api/v1/depots")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Active depots by name")
    List<DepotView> depots() {
        return fleet.depots();
    }

    @PostMapping("/api/v1/depots")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a depot where vehicles load and start their routes")
    DepotView createDepot(@Valid @RequestBody DepotRequest request) {
        return fleet.createDepot(request.toCommand());
    }

    @PutMapping("/api/v1/depots/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a depot")
    DepotView updateDepot(@PathVariable UUID id, @Valid @RequestBody DepotRequest request) {
        return fleet.updateDepot(id, request.toCommand());
    }

    @DeleteMapping("/api/v1/depots/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a depot without vehicles")
    void archiveDepot(@PathVariable UUID id) {
        fleet.archiveDepot(id);
    }

    @GetMapping("/api/v1/vehicles")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Vehicles by name, with capacity per dimension in base units (g, cm3, pieces)")
    List<VehicleView> vehicles() {
        return fleet.vehicles();
    }

    @PostMapping("/api/v1/vehicles")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a vehicle; capacity has one value per capacity dimension of the organization")
    VehicleView createVehicle(@Valid @RequestBody VehicleRequest request) {
        return fleet.createVehicle(request.toCommand());
    }

    @PutMapping("/api/v1/vehicles/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a vehicle, or send it to maintenance")
    VehicleView updateVehicle(@PathVariable UUID id, @Valid @RequestBody VehicleRequest request) {
        return fleet.updateVehicle(id, request.toCommand());
    }

    @DeleteMapping("/api/v1/vehicles/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a vehicle; past plans keep it")
    void archiveVehicle(@PathVariable UUID id) {
        fleet.archiveVehicle(id);
    }

    @GetMapping("/api/v1/drivers")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Drivers by name, with their weekly shifts and whether their license expires soon")
    List<DriverView> drivers() {
        return fleet.drivers();
    }

    @PostMapping("/api/v1/drivers")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a driver with their weekly shifts")
    DriverView createDriver(@Valid @RequestBody DriverRequest request) {
        return fleet.createDriver(request.toCommand());
    }

    @PutMapping("/api/v1/drivers/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a driver")
    DriverView updateDriver(@PathVariable UUID id, @Valid @RequestBody DriverRequest request) {
        return fleet.updateDriver(id, request.toCommand());
    }

    @PutMapping("/api/v1/drivers/{id}/shifts")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Replace a driver's weekly shifts; days left out are days off")
    DriverView replaceShifts(@PathVariable UUID id, @RequestBody Map<DayOfWeek, @Valid @NotNull ShiftRequest> shifts) {
        return fleet.replaceShifts(id, toShifts(shifts));
    }

    @DeleteMapping("/api/v1/drivers/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a driver; past plans keep them")
    void archiveDriver(@PathVariable UUID id) {
        fleet.archiveDriver(id);
    }

    @GetMapping("/api/v1/fleet/archived")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Archived depots, vehicles and drivers, the latest first, with what keeps each from coming back")
    List<ArchivedView> archived() {
        return fleet.archived();
    }

    @PostMapping("/api/v1/depots/{id}/restore")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Bring an archived depot back")
    void restoreDepot(@PathVariable UUID id) {
        fleet.restore(Catalog.DEPOT, id);
    }

    @PostMapping("/api/v1/vehicles/{id}/restore")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Bring an archived vehicle back; its depot must be active and its plate free")
    void restoreVehicle(@PathVariable UUID id) {
        fleet.restore(Catalog.VEHICLE, id);
    }

    @PostMapping("/api/v1/drivers/{id}/restore")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Bring an archived driver back")
    void restoreDriver(@PathVariable UUID id) {
        fleet.restore(Catalog.DRIVER, id);
    }

    @GetMapping("/api/v1/availability/{date}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Which vehicles go out on a day and with whom: as saved, or proposed from the shifts")
    AvailabilityView availability(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return fleet.availability(date);
    }

    @PutMapping("/api/v1/availability/{date}")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Save the day's availability; vehicles left out stay at the depot")
    AvailabilityView saveAvailability(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Valid @RequestBody AvailabilityRequest request) {
        return fleet.saveAvailability(date, request.assignments().stream().map(AssignmentRequest::toAssignment)
                .toList());
    }

    private static Map<DayOfWeek, Shift> toShifts(Map<DayOfWeek, ShiftRequest> requests) {
        Map<DayOfWeek, Shift> shifts = new EnumMap<>(DayOfWeek.class);
        if (requests != null) {
            requests.forEach((day, shift) -> shifts.put(day, new Shift(shift.starts(), shift.ends())));
        }
        return shifts;
    }

    record DepotRequest(
            @NotBlank @Size(max = 80) String name,
            @Size(max = 200) String address,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @NotNull LocalTime loadingOpens,
            @NotNull LocalTime loadingCloses) {

        DepotCommand toCommand() {
            return new DepotCommand(name, address, latitude, longitude, loadingOpens, loadingCloses);
        }
    }

    record VehicleRequest(
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Size(max = 15) String plate,
            @NotNull VehicleType type,
            @NotEmpty @Size(max = 4) List<@NotNull @Positive Long> capacity,
            Set<VehicleSkill> skills,
            @NotNull UUID depotId,
            @Min(0) @Max(100_000_000) Long fixedCostCents,
            @Min(0) @Max(100_000_000) Long costPerKmCents,
            VehicleStatus status,
            FuelType fuelType,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("200") @Digits(integer = 3, fraction = 2)
            BigDecimal fuelPer100Km,
            UUID returnDepotId) {

        VehicleCommand toCommand() {
            return new VehicleCommand(name, plate, type, capacity, skills, depotId, fixedCostCents, costPerKmCents,
                    status, fuelType, fuelPer100Km, returnDepotId);
        }
    }

    /**
     * @param licenseNumber required for drivers, with {@code licenseExpiresOn}; a sales rep may leave both out
     * @param role DRIVER (the default) or SALES_REP
     * @param homeDepotId where a sales rep starts and ends the day
     */
    record DriverRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Size(max = 25) String phone,
            @Size(max = 30) String licenseNumber,
            LocalDate licenseExpiresOn,
            UUID defaultVehicleId,
            @Min(60) @Max(960) Integer maxWorkMinutes,
            Map<DayOfWeek, @Valid @NotNull ShiftRequest> shifts,
            WorkRole role,
            UUID homeDepotId) {

        DriverCommand toCommand() {
            return new DriverCommand(fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId,
                    maxWorkMinutes, toShifts(shifts), role, homeDepotId);
        }
    }

    record ShiftRequest(@NotNull LocalTime starts, @NotNull LocalTime ends) {
    }

    record AvailabilityRequest(@NotNull @Size(max = 500) List<@Valid @NotNull AssignmentRequest> assignments) {
    }

    record AssignmentRequest(
            @NotNull UUID vehicleId,
            UUID driverId,
            @NotNull LocalTime starts,
            @NotNull LocalTime ends,
            @Size(max = 200) String notes) {

        Assignment toAssignment() {
            return new Assignment(vehicleId, driverId, starts, ends, notes);
        }
    }
}
