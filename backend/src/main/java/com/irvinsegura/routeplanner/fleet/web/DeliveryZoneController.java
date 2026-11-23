package com.irvinsegura.routeplanner.fleet.web;

import com.irvinsegura.routeplanner.fleet.application.DeliveryZoneService;
import com.irvinsegura.routeplanner.fleet.application.DeliveryZoneService.DeliveryZoneCommand;
import com.irvinsegura.routeplanner.fleet.application.DeliveryZoneService.DeliveryZoneView;
import com.irvinsegura.routeplanner.fleet.domain.model.RestrictedZone;
import com.irvinsegura.routeplanner.fleet.web.ZoneController.CornerRequest;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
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
class DeliveryZoneController {

    private final DeliveryZoneService zones;

    DeliveryZoneController(DeliveryZoneService zones) {
        this.zones = zones;
    }

    @GetMapping("/api/v1/delivery-zones")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Delivery zones by name, each with its polygon and color")
    List<DeliveryZoneView> zones() {
        return zones.zones();
    }

    @PostMapping("/api/v1/delivery-zones")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Draw an area to break results down by; without a color it takes the next one")
    DeliveryZoneView create(@Valid @RequestBody DeliveryZoneRequest request) {
        return zones.create(request.toCommand());
    }

    @PutMapping("/api/v1/delivery-zones/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a delivery zone; results by zone use it as it is now")
    DeliveryZoneView update(@PathVariable UUID id, @Valid @RequestBody DeliveryZoneRequest request) {
        return zones.update(id, request.toCommand());
    }

    @DeleteMapping("/api/v1/delivery-zones/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a delivery zone")
    void archive(@PathVariable UUID id) {
        zones.archive(id);
    }

    record DeliveryZoneRequest(
            @NotBlank @Size(max = 80) String name,
            @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
            @NotNull @Size(min = 3, max = RestrictedZone.MAX_CORNERS + 1) List<@Valid @NotNull CornerRequest> area) {

        DeliveryZoneCommand toCommand() {
            return new DeliveryZoneCommand(name, color, area.stream().map(CornerRequest::toCorner).toList());
        }
    }
}
