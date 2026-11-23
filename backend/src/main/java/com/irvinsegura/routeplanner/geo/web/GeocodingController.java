package com.irvinsegura.routeplanner.geo.web;

import com.irvinsegura.routeplanner.geo.GeocodingService;
import com.irvinsegura.routeplanner.geo.GeocodingService.AddressQuery;
import com.irvinsegura.routeplanner.geo.GeocodingService.PlaceAddress;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Geo")
@SecurityRequirement(name = "bearerAuth")
class GeocodingController {

    private final GeocodingService geocoding;

    GeocodingController(GeocodingService geocoding) {
        this.geocoding = geocoding;
    }

    @PostMapping("/api/v1/geo/geocode")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Find the point of an address; imprecise results should be checked on the map")
    GeocodeResponse geocode(@Valid @RequestBody GeocodeRequest request) {
        return geocoding.geocode(new AddressQuery(request.line(), request.neighborhood(), request.postalCode(),
                        request.city(), request.state()))
                .map(result -> new GeocodeResponse(true, result.point().latitude(), result.point().longitude(),
                        result.confidence(), result.formattedAddress(), result.precise()))
                .orElse(new GeocodeResponse(false, null, null, 0, null, false));
    }

    @PostMapping("/api/v1/geo/reverse")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "The address at a point picked on the map; 204 when none is known there")
    ResponseEntity<PlaceAddress> reverse(@Valid @RequestBody ReverseRequest request) {
        Optional<PlaceAddress> address = geocoding.reverse(new GeoPoint(request.latitude(), request.longitude()));
        return address.isPresent() ? ResponseEntity.ok(address.get()) : ResponseEntity.noContent().build();
    }

    record ReverseRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {
    }

    record GeocodeRequest(
            @Size(max = 200) String line,
            @Size(max = 120) String neighborhood,
            @Size(max = 10) String postalCode,
            @Size(max = 120) String city,
            @Size(max = 80) String state) {
    }

    record GeocodeResponse(boolean found, Double latitude, Double longitude, double confidence,
            String formattedAddress, boolean precise) {
    }
}
