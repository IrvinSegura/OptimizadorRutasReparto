package com.irvinsegura.routeplanner.planning.web;

import com.irvinsegura.routeplanner.planning.application.PlanAdjustmentService;
import com.irvinsegura.routeplanner.planning.application.PlanAdjustmentService.MoveStop;
import com.irvinsegura.routeplanner.planning.application.PlanViews.RouteGeometry;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioChanges;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioDetail;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioSummary;
import com.irvinsegura.routeplanner.planning.application.PlanViews.StopPlacements;
import com.irvinsegura.routeplanner.planning.application.PlanningService;
import com.irvinsegura.routeplanner.planning.application.RouteDocumentService;
import com.irvinsegura.routeplanner.planning.application.PlanningService.NewScenario;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer.Explanation;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RenderedDocument;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Tag(name = "Plans")
@SecurityRequirement(name = "bearerAuth")
class PlanController {

    private final PlanningService planning;
    private final PlanAdjustmentService adjustments;
    private final RouteDocumentService documents;
    private final PlanEventsHub hub;

    PlanController(PlanningService planning, PlanAdjustmentService adjustments, RouteDocumentService documents,
            PlanEventsHub hub) {
        this.planning = planning;
        this.adjustments = adjustments;
        this.documents = documents;
        this.hub = hub;
    }

    @GetMapping("/api/v1/plans")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Scenarios of a day, newest first")
    List<ScenarioSummary> list(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return planning.list(date);
    }

    @PostMapping("/api/v1/plans")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "New scenario with a snapshot of the day's pending orders and available vehicles")
    ScenarioDetail create(@Valid @RequestBody NewPlanRequest request) {
        return planning.create(new NewScenario(request.serviceDate(), request.depotId(), request.name(),
                request.weightProfile(), request.timeLimitSeconds()));
    }

    @GetMapping("/api/v1/plans/{id}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "A scenario with its orders, vehicles and best plan (times in seconds since midnight)")
    ScenarioDetail get(@PathVariable UUID id) {
        return planning.get(id);
    }

    @PostMapping("/api/v1/plans/{id}/solve")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Optimize in the background; follow it on /events or by reading the scenario")
    ScenarioSummary solve(@PathVariable UUID id) {
        return planning.solve(id);
    }

    @GetMapping("/api/v1/plans/{id}/stops/{visitId}/placements")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Every place a stop of a draft could go, with the plan as it would be")
    StopPlacements placements(@PathVariable UUID id, @PathVariable String visitId) {
        return adjustments.placements(id, visitId);
    }

    @PostMapping("/api/v1/plans/{id}/stops/{visitId}/move")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Move a stop of a draft to a vehicle and place (best place when none), or out of the plan")
    ScenarioDetail move(@PathVariable UUID id, @PathVariable String visitId, @RequestBody MoveStopRequest request) {
        return adjustments.move(id, visitId, new MoveStop(request.vehicleId(), request.position(),
                request.pin() == null || request.pin()));
    }

    @PostMapping("/api/v1/plans/{id}/stops/{visitId}/pin")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Fix a stop of a draft to its vehicle, or free it, for the next optimization")
    ScenarioDetail pinStop(@PathVariable UUID id, @PathVariable String visitId,
            @Valid @RequestBody PinRequest request) {
        return adjustments.pinStop(id, visitId, request.pinned());
    }

    @PostMapping("/api/v1/plans/{id}/routes/{vehicleId}/lock")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Fix a route of a draft as it is, or free it, for the next optimization")
    ScenarioDetail lockRoute(@PathVariable UUID id, @PathVariable UUID vehicleId,
            @Valid @RequestBody LockRequest request) {
        return adjustments.lockRoute(id, vehicleId, request.locked());
    }

    @GetMapping("/api/v1/plans/{id}/changes")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Orders of the day that are new or gone since the scenario's snapshot")
    ScenarioChanges changes(@PathVariable UUID id) {
        return planning.changes(id);
    }

    @PostMapping("/api/v1/plans/{id}/refresh")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Take the day's orders again and optimize from the current plan; a published plan gets a "
            + "new draft to publish over it")
    ScenarioSummary refresh(@PathVariable UUID id) {
        return planning.refresh(id);
    }

    @PostMapping("/api/v1/plans/{id}/stop")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Stop optimizing and keep the best plan found so far")
    ScenarioSummary stop(@PathVariable UUID id) {
        return planning.stop(id);
    }

    @GetMapping(path = "/api/v1/plans/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Server-sent events: 'status' on connect, then 'progress' as the plan improves")
    SseEmitter events(@PathVariable UUID id) {
        return hub.subscribe(planning.get(id).summary());
    }

    @GetMapping("/api/v1/plans/{id}/explanation")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Why orders were left out and which hard rules the plan breaks")
    Explanation explanation(@PathVariable UUID id) {
        return planning.explanation(id);
    }

    @GetMapping("/api/v1/plans/{id}/geometry")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Each route's line on the map")
    List<RouteGeometry> geometry(@PathVariable UUID id) {
        return planning.geometry(id);
    }

    @PostMapping("/api/v1/plans/{id}/publish")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Make it the plan of the day; its orders become planned. Replaces the plan published "
            + "for the same day and depot while no driver has started it")
    ScenarioSummary publish(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return planning.publish(id, UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/api/v1/plans/{id}/unpublish")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Withdraw the plan of the day; its orders become pending again")
    ScenarioSummary unpublish(@PathVariable UUID id) {
        return planning.unpublish(id);
    }

    @DeleteMapping("/api/v1/plans/{id}")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a scenario that is neither being optimized nor published")
    void archive(@PathVariable UUID id) {
        planning.archive(id);
    }

    @GetMapping(path = "/api/v1/plans/{id}/routes/{vehicleId}/route-sheet.pdf",
            produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Route sheet of a vehicle: its stops in delivery order, what to hand over and collect")
    ResponseEntity<byte[]> routeSheet(@PathVariable UUID id, @PathVariable UUID vehicleId) {
        return download(documents.routeSheet(id, vehicleId));
    }

    @GetMapping(path = "/api/v1/plans/{id}/routes/{vehicleId}/manifest.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Load manifest of a vehicle: what goes on it, last delivery first")
    ResponseEntity<byte[]> manifest(@PathVariable UUID id, @PathVariable UUID vehicleId) {
        return download(documents.loadManifest(id, vehicleId));
    }

    @GetMapping(path = "/api/v1/plans/{id}/route-sheets.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Every route's sheet and manifest in one file, to print the whole day")
    ResponseEntity<byte[]> allRouteSheets(@PathVariable UUID id) {
        return download(documents.allRoutes(id));
    }

    private static ResponseEntity<byte[]> download(RenderedDocument document) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(document.fileName(), StandardCharsets.UTF_8)
                        .build()
                        .toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(document.content());
    }

    /**
     * @param depotId only that depot's vehicles; omit for every depot
     * @param timeLimitSeconds how long the optimizer may run; 30 by default
     */
    /**
     * @param vehicleId null leaves the stop out of the plan
     * @param position from 0; null for the best place
     * @param pin fix it to the vehicle; true when omitted
     */
    record MoveStopRequest(UUID vehicleId, @Min(0) Integer position, Boolean pin) {
    }

    record PinRequest(@NotNull Boolean pinned) {
    }

    record LockRequest(@NotNull Boolean locked) {
    }

    record NewPlanRequest(
            @NotNull LocalDate serviceDate,
            UUID depotId,
            @Size(max = 80) String name,
            WeightProfile weightProfile,
            @Min(5) @Max(600) Integer timeLimitSeconds) {
    }
}
