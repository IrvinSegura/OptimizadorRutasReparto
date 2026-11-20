package com.irvinsegura.routeplanner.analytics.web;

import com.irvinsegura.routeplanner.analytics.application.TrafficLearningService;
import com.irvinsegura.routeplanner.analytics.application.TrafficLearningService.TrafficSuggestion;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Traffic factors learned from the GPS, what they would have changed, and turning them on for travel times.
 */
@RestController
@Tag(name = "Analytics")
@SecurityRequirement(name = "bearerAuth")
class TrafficController {

    private final TrafficLearningService learning;

    TrafficController(TrafficLearningService learning) {
        this.learning = learning;
    }

    @GetMapping("/api/v1/analytics/suggestions/traffic")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Learned traffic factors by kind of day and hour, whether they apply, and the estimates of "
            + "the last two weeks with and without them")
    TrafficSuggestion traffic() {
        return learning.suggestion();
    }

    @PostMapping("/api/v1/analytics/suggestions/traffic/learn")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Learn the factors again from the last eight weeks now; it also runs every night")
    TrafficSuggestion learn() {
        return learning.learn();
    }

    @PutMapping("/api/v1/analytics/suggestions/traffic/activation")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Apply the learned factors to plans, mid-day changes and arrival estimates, or stop",
            description = "Plans already made keep their times; the next optimization and estimate use the change")
    TrafficSuggestion activation(@RequestBody Activation request, @AuthenticationPrincipal Jwt jwt) {
        return learning.setEnabled(request.enabled(), UUID.fromString(jwt.getSubject()));
    }

    record Activation(boolean enabled) {
    }
}
