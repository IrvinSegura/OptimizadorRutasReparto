package com.irvinsegura.routeplanner.customers.web;

import com.irvinsegura.routeplanner.customers.application.CustomerImportService;
import com.irvinsegura.routeplanner.customers.application.CustomerService;
import com.irvinsegura.routeplanner.customers.application.CustomerService.CustomerCommand;
import com.irvinsegura.routeplanner.customers.application.CustomerService.LocationCommand;
import com.irvinsegura.routeplanner.customers.application.CustomerService.ReviewQueue;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.CustomerSummary;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository.ArchivedCustomer;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.CustomerView;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.LocationView;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(name = "Customers")
@SecurityRequirement(name = "bearerAuth")
class CustomerController {

    private final CustomerService customers;
    private final CustomerImportService imports;

    CustomerController(CustomerService customers, CustomerImportService imports) {
        this.customers = customers;
        this.imports = imports;
    }

    @GetMapping("/api/v1/customers")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Customers whose name or code contains the text, by name, with their main location")
    PageResult<CustomerSummary> search(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(500) int size) {
        return customers.search(q, page, size);
    }

    @GetMapping("/api/v1/customers/{id}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "A customer with all its locations")
    CustomerView get(@PathVariable UUID id) {
        return customers.get(id);
    }

    @PostMapping("/api/v1/customers")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a customer with its main location; without coordinates the address is geocoded")
    CustomerView create(@Valid @RequestBody CreateCustomerRequest request) {
        return customers.create(request.customer().toCommand(), request.location().toCommand());
    }

    @PutMapping("/api/v1/customers/{id}")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Change a customer's name and contact details")
    CustomerView update(@PathVariable UUID id, @Valid @RequestBody CustomerRequest request) {
        return customers.update(id, request.toCommand());
    }

    @DeleteMapping("/api/v1/customers/{id}")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a customer; its past orders and plans keep it")
    void archive(@PathVariable UUID id) {
        customers.archive(id);
    }

    @GetMapping("/api/v1/customers/archived")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Archived customers, the latest first; codeTaken says an active customer has the code now")
    List<ArchivedCustomer> archived() {
        return customers.archived();
    }

    @PostMapping("/api/v1/customers/{id}/restore")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Bring an archived customer back with its places")
    void restore(@PathVariable UUID id) {
        customers.restore(id);
    }

    @PostMapping("/api/v1/customers/{id}/locations")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a location (a branch) to a customer")
    LocationView addLocation(@PathVariable UUID id, @Valid @RequestBody LocationRequest request) {
        return customers.addLocation(id, request.toCommand());
    }

    @PutMapping("/api/v1/customers/{id}/locations/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Change a location: address, point, hours, service time and requirements")
    LocationView updateLocation(@PathVariable UUID id, @PathVariable UUID locationId,
            @Valid @RequestBody LocationRequest request) {
        return customers.updateLocation(id, locationId, request.toCommand());
    }

    @DeleteMapping("/api/v1/customers/{id}/locations/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a location; a customer keeps at least one")
    void archiveLocation(@PathVariable UUID id, @PathVariable UUID locationId) {
        customers.archiveLocation(id, locationId);
    }

    @GetMapping("/api/v1/customers/locations/review")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Locations whose point a person should check on the map, with the geocoder's suggestion")
    ReviewQueue reviewQueue(@RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
        return customers.reviewQueue(limit);
    }

    @PutMapping("/api/v1/customers/locations/{locationId}/point")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Place a location on the map; the point is confirmed")
    LocationView placeOnMap(@PathVariable UUID locationId, @Valid @RequestBody PointRequest request) {
        return customers.placeOnMap(locationId, request.latitude(), request.longitude());
    }

    @PutMapping("/api/v1/customers/locations/{locationId}/service-time")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Set only how long a visit takes at the location, e.g. as past visits suggest")
    LocationView setServiceTime(@PathVariable UUID locationId, @Valid @RequestBody ServiceTimeRequest request) {
        return customers.setServiceTime(locationId, request.minutes());
    }

    @PostMapping(path = "/api/v1/customers/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Import customers from CSV or Excel; dryRun=true checks the file without saving",
            description = "Any row with errors saves nothing, unless skipInvalid=true: then the good rows are saved")
    ImportReport importFile(@RequestPart("file") MultipartFile file,
            @RequestParam(defaultValue = "false") boolean dryRun,
            @RequestParam(defaultValue = "false") boolean skipInvalid) throws IOException {
        return imports.importFile(file.getOriginalFilename(), file.getBytes(), dryRun, skipInvalid);
    }

    record CreateCustomerRequest(@Valid @NotNull CustomerRequest customer, @Valid @NotNull LocationRequest location) {
    }

    record CustomerRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 120) String contactName,
            @Size(max = 25) String phone,
            @Size(max = 254) String email,
            @Pattern(regexp = "es|en") String language) {

        CustomerCommand toCommand() {
            return new CustomerCommand(code, name, contactName, phone, email, language);
        }
    }

    record LocationRequest(
            @Size(max = 60) String label,
            @NotBlank @Size(max = 200) String addressLine,
            @Size(max = 120) String neighborhood,
            @Size(max = 10) String postalCode,
            @Size(max = 120) String city,
            @Size(max = 80) String state,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(1) @Max(240) Integer serviceMinutes,
            @Size(max = 500) String accessNotes,
            Set<VehicleSkill> requiredSkills,
            Map<DayOfWeek, @Size(max = 6) List<@NotNull TimeWindow>> windows,
            UUID preferredDriverId,
            TimeWindow preferredWindow) {

        LocationCommand toCommand() {
            return new LocationCommand(label, addressLine, neighborhood, postalCode, city, state, latitude, longitude,
                    serviceMinutes, accessNotes, requiredSkills, windows, preferredDriverId, preferredWindow);
        }
    }

    record ServiceTimeRequest(@NotNull @Min(1) @Max(240) Integer minutes) {
    }

    record PointRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {
    }
}
