package com.irvinsegura.routeplanner.organizations.web;

import com.irvinsegura.routeplanner.organizations.Brand;
import com.irvinsegura.routeplanner.organizations.application.OrganizationService;
import com.irvinsegura.routeplanner.organizations.domain.model.Organization;
import com.irvinsegura.routeplanner.organizations.application.OrganizationSettingsService;
import com.irvinsegura.routeplanner.organizations.application.OrganizationSettingsService.OrganizationView;
import com.irvinsegura.routeplanner.organizations.application.OrganizationSettingsService.UpdateSettingsCommand;
import com.irvinsegura.routeplanner.organizations.domain.model.CapacityDimension;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationSettings;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The organization of the signed-in user, taken from their access token: there is no way to name another one.
 */
@RestController
@Tag(name = "Organization")
@SecurityRequirement(name = "bearerAuth")
class OrganizationController {

    private final OrganizationSettingsService settings;
    private final OrganizationService organizations;

    OrganizationController(OrganizationSettingsService settings, OrganizationService organizations) {
        this.settings = settings;
        this.organizations = organizations;
    }

    @GetMapping("/api/v1/organization/contact")
    @Operation(summary = "The phone customers see on their tracking page and drivers call from the app")
    ContactResponse contact() {
        return new ContactResponse(organizations.contactPhoneOf(TenantContext.requireOrganizationId()).orElse(null));
    }

    @PutMapping("/api/v1/organization/contact")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Change the contact phone; an empty one hides the call buttons")
    ContactResponse changeContact(@Valid @RequestBody ContactRequest request) {
        return new ContactResponse(organizations.changeContactPhone(TenantContext.requireOrganizationId(),
                request.phone()));
    }

    record ContactRequest(@Size(max = 30) String phone) {
    }

    @PutMapping("/api/v1/organization/name")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Change the organization's name, the one its team, drivers and customers see")
    NameResponse rename(@Valid @RequestBody NameRequest request) {
        return new NameResponse(organizations.rename(TenantContext.requireOrganizationId(), request.name()));
    }

    record NameRequest(@NotBlank @Size(max = Organization.MAX_NAME_LENGTH) String name) {
    }

    record NameResponse(String name) {
    }

    record ContactResponse(String phone) {
    }

    @GetMapping("/api/v1/organization/brand")
    @Operation(summary = "The color and logo customers see on their tracking page")
    Brand brand() {
        return organizations.brandOf(TenantContext.requireOrganizationId());
    }

    @PutMapping("/api/v1/organization/brand/color")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Change the brand color (#rrggbb); an empty one goes back to the platform's blue")
    Brand changeBrandColor(@Valid @RequestBody BrandColorRequest request) {
        return organizations.changeBrandColor(TenantContext.requireOrganizationId(), request.color());
    }

    @PutMapping("/api/v1/organization/brand/logo")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Upload the logo: PNG, JPEG or WebP, up to 1 MB, sent as the request body")
    Brand changeLogo(@RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType, @RequestBody byte[] content) {
        return organizations.changeLogo(TenantContext.requireOrganizationId(), contentType, content);
    }

    @DeleteMapping("/api/v1/organization/brand/logo")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Remove the logo; the tracking page shows the organization's initials instead")
    Brand removeLogo() {
        return organizations.removeLogo(TenantContext.requireOrganizationId());
    }

    record BrandColorRequest(@Size(max = 7) String color) {
    }

    @GetMapping("/api/v1/organization")
    @Operation(summary = "The organization and its operating settings")
    OrganizationView get() {
        return settings.get(TenantContext.requireOrganizationId());
    }

    @PutMapping("/api/v1/organization/settings")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Change the operating settings: time zone, currency, capacity dimensions, costs and rules")
    OrganizationView update(@Valid @RequestBody SettingsRequest request) {
        return settings.update(TenantContext.requireOrganizationId(), new UpdateSettingsCommand(request.timeZone(),
                request.currency(), request.locale(), request.capacityDimensions(), request.costPerKmCents(),
                request.costPerHourCents(), request.vehicleFixedCostCents(), request.geofenceRadiusMeters(),
                request.windowToleranceMinutes(), request.requirePhoto(), request.requireSignature(),
                request.cashOnDelivery(), request.locationRetentionDays()));
    }

    // Field bounds are checked again by the domain; these only reject malformed payloads early
    record SettingsRequest(
            @NotBlank @Size(max = 64) String timeZone,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotBlank @Size(max = 35) String locale,
            @NotEmpty @Size(max = OrganizationSettings.MAX_CAPACITY_DIMENSIONS) List<@NotNull CapacityDimension> capacityDimensions,
            @Min(0) @Max(OrganizationSettings.MAX_COST_CENTS) long costPerKmCents,
            @Min(0) @Max(OrganizationSettings.MAX_COST_CENTS) long costPerHourCents,
            @Min(0) @Max(OrganizationSettings.MAX_COST_CENTS) long vehicleFixedCostCents,
            int geofenceRadiusMeters,
            int windowToleranceMinutes,
            boolean requirePhoto,
            boolean requireSignature,
            boolean cashOnDelivery,
            int locationRetentionDays) {
    }
}
