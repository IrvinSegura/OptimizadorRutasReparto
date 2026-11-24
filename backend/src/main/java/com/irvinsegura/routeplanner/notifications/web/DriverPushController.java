package com.irvinsegura.routeplanner.notifications.web;

import com.irvinsegura.routeplanner.identity.DriverClaims;
import com.irvinsegura.routeplanner.notifications.application.DriverPushService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The driver app subscribes its phone to notices about route changes. Under /api/v1/driver/**: drivers only.
 */
@RestController
@Tag(name = "Driver app")
@SecurityRequirement(name = "bearerAuth")
class DriverPushController {

    private final DriverPushService push;

    DriverPushController(DriverPushService push) {
        this.push = push;
    }

    @GetMapping("/api/v1/driver/push")
    @Operation(summary = "The VAPID key to subscribe with; null when the platform sends no notices")
    PushKey key() {
        return new PushKey(push.publicKey().orElse(null));
    }

    @PutMapping("/api/v1/driver/push")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Subscribe this phone, replacing its previous subscription")
    void subscribe(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SubscriptionRequest request) {
        push.subscribe(UUID.fromString(jwt.getSubject()), deviceOf(jwt), request.endpoint(), request.keys().p256dh(),
                request.keys().auth());
    }

    @DeleteMapping("/api/v1/driver/push")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Stop the notices on this phone")
    void unsubscribe(@AuthenticationPrincipal Jwt jwt) {
        push.unsubscribe(deviceOf(jwt));
    }

    private static UUID deviceOf(Jwt jwt) {
        return UUID.fromString(jwt.getClaimAsString(DriverClaims.DEVICE));
    }

    record PushKey(String publicKey) {
    }

    /** As the browser's PushSubscription.toJSON() gives it. */
    record SubscriptionRequest(@NotBlank @Size(max = 2048) String endpoint, @NotNull @Valid Keys keys) {
    }

    record Keys(@NotBlank @Size(max = 200) String p256dh, @NotBlank @Size(max = 100) String auth) {
    }
}
