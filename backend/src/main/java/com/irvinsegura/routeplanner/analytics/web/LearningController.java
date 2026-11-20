package com.irvinsegura.routeplanner.analytics.web;

import com.irvinsegura.routeplanner.analytics.application.DemandForecastService;
import com.irvinsegura.routeplanner.analytics.application.DemandForecastService.DemandSuggestions;
import com.irvinsegura.routeplanner.analytics.application.LearningService;
import com.irvinsegura.routeplanner.analytics.application.LearningService.LocationSuggestion;
import com.irvinsegura.routeplanner.analytics.application.LearningService.ServiceTimeSuggestion;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * What past visits suggest changing. Applying a suggestion happens where the data lives, e.g.
 * {@code PUT /api/v1/customers/locations/{id}/service-time} or {@code .../{id}/point}.
 */
@RestController
@Tag(name = "Analytics")
@SecurityRequirement(name = "bearerAuth")
class LearningController {

    private final LearningService learning;
    private final DemandForecastService demand;

    LearningController(LearningService learning, DemandForecastService demand) {
        this.learning = learning;
        this.demand = demand;
    }

    @GetMapping("/api/v1/analytics/suggestions/demand")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Places expected to order on a day that have not ordered yet, surest first",
            description = "From each place's orders in the last 12 weeks: its habit on that weekday, or how often it "
                    + "orders (Croston). Comes with how the forecast did over the last four weeks. The order is "
                    + "created with POST /api/v1/orders")
    DemandSuggestions demand(@RequestParam(required = false) LocalDate date) {
        return demand.suggestions(date);
    }

    @PostMapping("/api/v1/analytics/suggestions/demand/{locationId}/dismiss")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Hide a place's forecast for that day; it shows again the next day it is expected")
    void dismissDemand(@PathVariable UUID locationId, @RequestParam LocalDate date, @AuthenticationPrincipal Jwt jwt) {
        demand.dismiss(locationId, date, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/v1/analytics/suggestions/service-times")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Places whose recent visits take noticeably longer or shorter than planned, biggest first")
    List<ServiceTimeSuggestion> serviceTimes() {
        return learning.serviceTimes();
    }

    @PostMapping("/api/v1/analytics/suggestions/service-times/{locationId}/dismiss")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Hide the place's suggestion until its visits point somewhere noticeably different")
    void dismiss(@PathVariable UUID locationId, @AuthenticationPrincipal Jwt jwt) {
        learning.dismissServiceTime(locationId, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/v1/analytics/suggestions/locations")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Places whose recent proofs agree on a spot noticeably away from their point, farthest first")
    List<LocationSuggestion> locations() {
        return learning.locations();
    }

    @PostMapping("/api/v1/analytics/suggestions/locations/{locationId}/dismiss")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Hide the place's location suggestion until its proofs point somewhere else")
    void dismissLocation(@PathVariable UUID locationId, @AuthenticationPrincipal Jwt jwt) {
        learning.dismissLocation(locationId, UUID.fromString(jwt.getSubject()));
    }
}
