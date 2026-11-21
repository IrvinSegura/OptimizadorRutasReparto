package com.irvinsegura.routeplanner.dispatch.web;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentInboxItem;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentView;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.InsertionOptions;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.OrderStop;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.ProofView;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteDetail;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.StopView;
import com.irvinsegura.routeplanner.dispatch.application.DriverChatService.DriverChat;
import com.irvinsegura.routeplanner.dispatch.application.DriverChatService.DriverChatInboxItem;
import com.irvinsegura.routeplanner.dispatch.application.DriverChatService;
import com.irvinsegura.routeplanner.dispatch.application.IncidentThreadService.IncidentThread;
import com.irvinsegura.routeplanner.dispatch.application.IncidentThreadService;
import com.irvinsegura.routeplanner.dispatch.application.IncidentReviewService;
import com.irvinsegura.routeplanner.dispatch.application.InsertionService;
import com.irvinsegura.routeplanner.dispatch.application.OfficeActionService;
import com.irvinsegura.routeplanner.dispatch.application.ProofService;
import com.irvinsegura.routeplanner.dispatch.application.RouteQueryService;
import com.irvinsegura.routeplanner.dispatch.domain.model.FailureReason;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The routes of the day as dispatchers follow and adjust them.
 */
@RestController
@Tag(name = "Dispatch")
@SecurityRequirement(name = "bearerAuth")
class DispatchController {

    private final RouteQueryService routes;
    private final OfficeActionService office;
    private final ProofService proofs;
    private final IncidentReviewService incidents;
    private final InsertionService insertion;
    private final IncidentThreadService threads;
    private final DriverChatService chats;

    DispatchController(RouteQueryService routes, OfficeActionService office, ProofService proofs,
            IncidentReviewService incidents, InsertionService insertion, IncidentThreadService threads,
            DriverChatService chats) {
        this.chats = chats;
        this.routes = routes;
        this.office = office;
        this.proofs = proofs;
        this.incidents = incidents;
        this.insertion = insertion;
        this.threads = threads;
    }

    @GetMapping("/api/v1/routes")
    @PreAuthorize(AccessRules.VIEW_ROUTES)
    @Operation(summary = "Routes of a day with their progress")
    List<RouteSummary> routes(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return routes.routes(date);
    }

    @GetMapping("/api/v1/routes/{id}")
    @PreAuthorize(AccessRules.VIEW_ROUTES)
    @Operation(summary = "A route with every stop, planned against actual, and its incidents")
    RouteDetail route(@PathVariable UUID id) {
        return routes.detail(id);
    }

    @GetMapping("/api/v1/orders/{id}/stop")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The stop and route that carry an order; 204 while no plan has placed it")
    ResponseEntity<OrderStop> stopOfOrder(@PathVariable UUID id) {
        Optional<OrderStop> stop = routes.stopOfOrder(id);
        return stop.isPresent() ? ResponseEntity.ok(stop.get()) : ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/stops/{id}/proof")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Proof of delivery with short-lived links to its photos and signature")
    ProofView proof(@PathVariable UUID id) {
        return proofs.proof(id);
    }

    @PostMapping("/api/v1/stops/{id}/proof/review")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark a proof as reviewed, e.g. one recorded outside the geofence")
    void review(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        proofs.reviewProof(id, UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/api/v1/stops/{id}/reassign")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Move a stop nobody has reached yet to the end of another route of the same day")
    StopView reassign(@PathVariable UUID id, @Valid @RequestBody ReassignRequest request) {
        return office.reassign(id, request.routeId());
    }

    @GetMapping("/api/v1/orders/{id}/insertion-options")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Where a pending order fits on the day's routes, best first, with what each costs")
    InsertionOptions insertionOptions(@PathVariable UUID id) {
        return insertion.options(id);
    }

    @PostMapping("/api/v1/orders/{id}/add-to-route")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Put a pending order on a route of its day, at the best place, even if it already left")
    StopView addToRoute(@PathVariable UUID id, @Valid @RequestBody AddToRouteRequest request) {
        return insertion.add(id, request.routeId());
    }

    @PostMapping("/api/v1/stops/{id}/outcome")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Record for the driver how a stop went: delivered in full, or not delivered and why",
            description = "For when the driver cannot (a broken phone, a call to the office); there is no proof")
    StopView recordOutcome(@PathVariable UUID id, @Valid @RequestBody OutcomeRequest request) {
        return office.recordOutcome(id, request.delivered(), request.reason(), request.notes());
    }

    @PostMapping("/api/v1/routes/{id}/close")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Finish a route the driver left open; its open stops close as not delivered",
            description = "reason applies to every stop still to visit (OUT_OF_TIME if empty); their orders can be "
                    + "rescheduled")
    RouteSummary close(@PathVariable UUID id, @Valid @RequestBody CloseRouteRequest request) {
        return office.closeRoute(id, request.reason(), request.notes());
    }

    @GetMapping("/api/v1/routes/unfinished")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Routes of the month before a day that nobody finished, oldest first")
    List<RouteSummary> unfinished(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate before) {
        return routes.unfinishedBefore(before);
    }

    @PostMapping("/api/v1/stops/{id}/cancel")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Take a stop off its route; its orders can be rescheduled")
    StopView cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest request) {
        return office.cancel(id, request.reason());
    }

    @GetMapping("/api/v1/incidents")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Incidents reported on the routes of a day, newest first")
    List<IncidentView> incidents(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) IncidentStatus status) {
        return incidents.incidents(date, status);
    }

    @PostMapping("/api/v1/incidents/{id}/resolve")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Mark an incident as attended")
    IncidentView resolve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ResolveRequest request) {
        return incidents.resolveIncident(id, UUID.fromString(jwt.getSubject()), request.notes());
    }

    @GetMapping("/api/v1/incident-threads")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The conversations about the incidents of the routes of those days, latest activity first",
            description = "At most " + IncidentThreadService.MAX_INBOX_DAYS + " days, both included")
    List<IncidentInboxItem> inbox(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return threads.between(from, to);
    }

    @GetMapping("/api/v1/driver-chats")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The general conversations with drivers of those days, latest activity first",
            description = "At most " + DriverChatService.MAX_INBOX_DAYS + " days, both included")
    List<DriverChatInboxItem> driverChats(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return chats.between(from, to);
    }

    @GetMapping("/api/v1/drivers/{id}/messages")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "A driver's general conversation with the office on a day, oldest first")
    DriverChat driverChat(@PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return chats.chat(id, date);
    }

    @PostMapping("/api/v1/drivers/{id}/messages")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Write to a driver in today's conversation; the driver's phone is notified",
            description = "The client gives the message its id, so sending it again does not repeat it")
    DriverChat postDriverMessage(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody MessageRequest request) {
        return chats.postFromOffice(id, UUID.fromString(jwt.getSubject()), request.id(), request.body());
    }

    @GetMapping("/api/v1/incidents/{id}/messages")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "An incident with its conversation between the office and the driver, oldest first")
    IncidentThread thread(@PathVariable UUID id) {
        return threads.thread(id);
    }

    @PostMapping("/api/v1/incidents/{id}/messages")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Write to the driver about an incident; the driver's phone is notified",
            description = "The client gives the message its id, so sending it again does not repeat it")
    IncidentThread post(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MessageRequest request) {
        return threads.postFromOffice(id, UUID.fromString(jwt.getSubject()), request.id(), request.body());
    }

    record MessageRequest(@NotNull UUID id, @NotNull @Size(max = IncidentMessage.MAX_BODY) String body) {
    }

    record ReassignRequest(@NotNull UUID routeId) {
    }

    record AddToRouteRequest(@NotNull UUID routeId) {
    }

    record CancelRequest(@Size(max = 500) String reason) {
    }

    /**
     * @param reason required when not delivered
     */
    record OutcomeRequest(boolean delivered, FailureReason reason, @Size(max = 300) String notes) {
    }

    record CloseRouteRequest(FailureReason reason, @Size(max = 300) String notes) {
    }

    record ResolveRequest(@Size(max = 500) String notes) {
    }
}
