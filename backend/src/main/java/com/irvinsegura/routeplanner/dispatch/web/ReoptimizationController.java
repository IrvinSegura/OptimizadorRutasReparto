package com.irvinsegura.routeplanner.dispatch.web;

import com.irvinsegura.routeplanner.dispatch.application.RedistributionService;
import com.irvinsegura.routeplanner.dispatch.application.ReoptimizationService;
import com.irvinsegura.routeplanner.dispatch.application.ReoptimizationService.RouteProposal;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A better order for the stops still ahead on the day's routes, as a difference the dispatcher applies.
 */
@RestController
@Tag(name = "Dispatch")
@SecurityRequirement(name = "bearerAuth")
class ReoptimizationController {

    private final ReoptimizationService reoptimization;
    private final RedistributionService redistribution;

    ReoptimizationController(ReoptimizationService reoptimization, RedistributionService redistribution) {
        this.reoptimization = reoptimization;
        this.redistribution = redistribution;
    }

    @GetMapping("/api/v1/routes/reoptimization")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "The day's unfinished routes whose remaining stops can go in a better order, biggest gain first")
    List<RouteProposal> day(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reoptimization.proposeDay(date);
    }

    @GetMapping("/api/v1/routes/{id}/reoptimization")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "A better order for the route's remaining stops, from where the vehicle is now")
    RouteProposal route(@PathVariable UUID id) {
        return reoptimization.propose(id);
    }

    @PostMapping("/api/v1/routes/{id}/reoptimization")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Put the remaining stops in the given order; 409 ROUTE_CHANGED if they changed meanwhile")
    RouteProposal apply(@PathVariable UUID id, @Valid @RequestBody ApplyRequest request) {
        return reoptimization.apply(id, request.order());
    }

    @GetMapping("/api/v1/routes/{id}/redistribution")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Which other route of the day would take each stop of this one nobody has reached yet, "
            + "for a vehicle that cannot go on")
    RedistributionService.Proposal redistribution(@PathVariable UUID id) {
        return redistribution.propose(id);
    }

    @PostMapping("/api/v1/routes/{id}/redistribution")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Move the stops as proposed: each receiving route with its stops ahead in the new order; "
            + "409 ROUTE_CHANGED if anything changed meanwhile")
    RedistributionService.Proposal redistribute(@PathVariable UUID id, @Valid @RequestBody RedistributeRequest request) {
        return redistribution.apply(id, request.routes().stream()
                .map(route -> new RedistributionService.ReceiverOrder(route.routeId(), route.order()))
                .toList());
    }

    record RedistributeRequest(@NotEmpty @Size(max = 100) List<@Valid @NotNull ReceivingRoute> routes) {
    }

    record ReceivingRoute(@NotNull UUID routeId, @NotEmpty @Size(max = 500) List<@NotNull UUID> order) {
    }

    record ApplyRequest(@NotEmpty @Size(max = 500) List<@NotNull UUID> order) {
    }
}
