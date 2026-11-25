package com.irvinsegura.routeplanner.sales.web;

import com.irvinsegura.routeplanner.sales.application.PresalesService;
import com.irvinsegura.routeplanner.sales.application.PresalesService.DayView;
import com.irvinsegura.routeplanner.sales.application.TerritoryService;
import com.irvinsegura.routeplanner.sales.application.TerritoryService.TerritoryView;
import com.irvinsegura.routeplanner.sales.application.VisitPlanService;
import com.irvinsegura.routeplanner.sales.application.VisitPlanService.VisitPlanCommand;
import com.irvinsegura.routeplanner.sales.application.VisitPlanService.VisitPlanView;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pre-sales in the panel: how often each store is visited, the territory that gives the stores to the reps, and the
 * reps' routes of each day.
 */
@RestController
@Tag(name = "Sales")
@SecurityRequirement(name = "bearerAuth")
class SalesController {

    private final VisitPlanService visitPlans;
    private final TerritoryService territories;
    private final PresalesService presales;

    SalesController(VisitPlanService visitPlans, TerritoryService territories, PresalesService presales) {
        this.visitPlans = visitPlans;
        this.territories = territories;
        this.presales = presales;
    }

    @GetMapping("/api/v1/sales/visit-plans")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Every store visited by the reps, how often and by whom")
    List<VisitPlanView> visitPlans() {
        return visitPlans.list();
    }

    @PutMapping("/api/v1/sales/visit-plans/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "How often a store's location is visited; keeps its rep and days while they still fit")
    VisitPlanView saveVisitPlan(@PathVariable UUID locationId, @Valid @RequestBody VisitPlanRequest request) {
        return visitPlans.save(locationId, new VisitPlanCommand(request.frequency(), request.visitsPerWeek(),
                request.allowedDays(), request.visitMinutes()));
    }

    @DeleteMapping("/api/v1/sales/visit-plans/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Stop visiting the store")
    void deleteVisitPlan(@PathVariable UUID locationId) {
        visitPlans.delete(locationId);
    }

    @PostMapping("/api/v1/sales/visit-plans:add-all")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Add every active store location that has no visit plan yet")
    AddedPlans addAll(@Valid @RequestBody AddAllRequest request) {
        return new AddedPlans(visitPlans.addAll(request.frequency(), request.visitsPerWeek(),
                request.visitMinutes()));
    }

    @GetMapping("/api/v1/sales/territories")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The latest territory plans")
    List<TerritoryPlan> territories() {
        return territories.recent();
    }

    @PostMapping("/api/v1/sales/territories")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Draw the territory in the background: a rep and days for every store; poll it until solved")
    TerritoryView solve(@Valid @RequestBody TerritoryRequest request, @AuthenticationPrincipal Jwt jwt) {
        return territories.start(request.maxVisitsPerDay(), request.timeLimitSeconds(),
                UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/v1/sales/territories/{id}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "A territory plan with each store's proposed rep and days and each rep's load")
    TerritoryView territory(@PathVariable UUID id) {
        return territories.view(id);
    }

    @PostMapping("/api/v1/sales/territories/{id}/apply")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Give every store in the plan its rep and days")
    AppliedTerritory apply(@PathVariable UUID id) {
        return new AppliedTerritory(territories.apply(id));
    }

    @GetMapping("/api/v1/sales/routes")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The reps' routes of a day and how their visits went")
    DayView routes(@RequestParam LocalDate date) {
        return presales.day(date);
    }

    @PostMapping("/api/v1/sales/routes:build")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Build the reps' routes of a day from the stores due, replacing those not started")
    DayView build(@RequestParam LocalDate date) {
        return presales.build(date);
    }

    record VisitPlanRequest(@NotNull VisitFrequency frequency,
            @Min(1) @Max(VisitPlan.MAX_VISITS_PER_WEEK) int visitsPerWeek,
            @NotEmpty Set<@NotNull DayOfWeek> allowedDays, @Min(1) @Max(120) int visitMinutes) {
    }

    record AddAllRequest(@NotNull VisitFrequency frequency,
            @Min(1) @Max(VisitPlan.MAX_VISITS_PER_WEEK) int visitsPerWeek, @Min(1) @Max(120) int visitMinutes) {
    }

    record AddedPlans(int added) {
    }

    record TerritoryRequest(@Min(1) @Max(TerritoryPlan.MAX_VISITS_PER_DAY) int maxVisitsPerDay,
            @Min(TerritoryPlan.MIN_SECONDS) @Max(TerritoryPlan.MAX_SECONDS) int timeLimitSeconds) {
    }

    record AppliedTerritory(int placed) {
    }
}
