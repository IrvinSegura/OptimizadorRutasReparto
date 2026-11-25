package com.irvinsegura.routeplanner.tracking.web;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import com.irvinsegura.routeplanner.tracking.application.TrackingService;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.IngestResult;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.RouteTracking;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.StopEtaView;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.VehiclePosition;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Ping;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * GPS from the drivers' phones, and where the trucks are for the dispatchers.
 */
@RestController
@Tag(name = "Tracking")
@SecurityRequirement(name = "bearerAuth")
class TrackingController {

    private final TrackingService tracking;
    private final TrackingEventsHub hub;

    TrackingController(TrackingService tracking, TrackingEventsHub hub) {
        this.tracking = tracking;
        this.hub = hub;
    }

    @PostMapping("/api/v1/driver/locations:batch")
    @Operation(summary = "GPS points the phone collected for its started route, sent in batches",
            description = "Imprecise points, impossible jumps and points already sent are dropped, so sending a "
                    + "batch again is harmless. suggestedArrival is set when the truck has been standing at a "
                    + "pending stop: the app offers to mark the arrival")
    IngestResult locations(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody LocationBatch request) {
        List<Ping> pings = request.points().stream()
                .map(point -> new Ping(point.recordedAt(), new GeoPoint(point.latitude(), point.longitude()),
                        point.accuracy(), point.speed(), point.heading(), point.battery()))
                .toList();
        return tracking.ingest(UUID.fromString(jwt.getSubject()), request.routeId(), pings);
    }

    @GetMapping("/api/v1/driver/routes/{id}/etas")
    @Operation(summary = "When the truck reaches each stop of the driver's route, estimated from where it is now",
            description = "Estimated again when older than two minutes, so the times keep moving even without GPS")
    List<StopEtaView> driverEtas(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return tracking.driverEtas(UUID.fromString(jwt.getSubject()), id);
    }

    @GetMapping("/api/v1/tracking/positions")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Every route of a day with where its truck was last seen")
    List<VehiclePosition> positions(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return tracking.positions(date);
    }

    @GetMapping("/api/v1/tracking/routes/{id}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "A route's position, arrival estimates and its path against the planned one")
    RouteTracking route(@PathVariable UUID id) {
        return tracking.route(id);
    }

    @GetMapping(path = "/api/v1/tracking/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Server-sent events of a day: 'ready' on connect, then 'position', 'route' and 'eta'")
    SseEmitter events(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return hub.subscribe(TenantContext.requireOrganizationId(), date);
    }

    record LocationBatch(@NotNull UUID routeId,
            @NotNull @Size(max = TrackingService.MAX_BATCH) List<@NotNull @Valid LocationPoint> points) {
    }

    /**
     * @param accuracy meters, as the phone reports it
     * @param speed meters per second
     * @param heading degrees from north
     */
    record LocationPoint(@NotNull Instant recordedAt,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @PositiveOrZero Double accuracy, @PositiveOrZero Double speed,
            @DecimalMin("0") @DecimalMax("360") Double heading, @Min(0) @Max(100) Integer battery) {
    }
}
