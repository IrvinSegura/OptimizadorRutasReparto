package com.irvinsegura.routeplanner.fleet.web;

import com.irvinsegura.routeplanner.fleet.application.ZoneService.Corner;
import com.irvinsegura.routeplanner.fleet.application.ZoneService.ZoneCommand;
import com.irvinsegura.routeplanner.fleet.application.ZoneService.ZoneView;
import com.irvinsegura.routeplanner.fleet.application.ZoneService;
import com.irvinsegura.routeplanner.fleet.domain.model.RestrictedZone;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
class ZoneController {

    private final ZoneService zones;

    ZoneController(ZoneService zones) {
        this.zones = zones;
    }

    @GetMapping("/api/v1/zones")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Restricted zones by name, each with its polygon and the vehicle types it keeps out")
    List<ZoneView> zones() {
        return zones.zones();
    }

    @PostMapping("/api/v1/zones")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Draw a zone some vehicle types may not enter, all day or between two hours")
    ZoneView create(@Valid @RequestBody ZoneRequest request) {
        return zones.create(request.toCommand());
    }

    @PutMapping("/api/v1/zones/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a restricted zone; plans already published keep the old one")
    ZoneView update(@PathVariable UUID id, @Valid @RequestBody ZoneRequest request) {
        return zones.update(id, request.toCommand());
    }

    @DeleteMapping("/api/v1/zones/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a restricted zone")
    void archive(@PathVariable UUID id) {
        zones.archive(id);
    }

    record ZoneRequest(
            @NotBlank @Size(max = 80) String name,
            @NotNull @Size(min = 3, max = RestrictedZone.MAX_CORNERS + 1) List<@Valid @NotNull CornerRequest> area,
            @NotEmpty Set<@NotNull VehicleType> blockedTypes,
            LocalTime restrictedFrom,
            LocalTime restrictedTo) {

        ZoneCommand toCommand() {
            return new ZoneCommand(name, area.stream().map(CornerRequest::toCorner).toList(), blockedTypes,
                    restrictedFrom, restrictedTo);
        }
    }

    record CornerRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {

        Corner toCorner() {
            return new Corner(latitude, longitude);
        }
    }
}
