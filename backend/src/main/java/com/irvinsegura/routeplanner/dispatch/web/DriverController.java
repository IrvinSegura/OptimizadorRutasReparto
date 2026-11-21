package com.irvinsegura.routeplanner.dispatch.web;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverDay;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverIncident;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.application.DriverActionService.ActionResult;
import com.irvinsegura.routeplanner.dispatch.application.DriverActionService.DriverAction;
import com.irvinsegura.routeplanner.dispatch.application.DriverActionService.DriverContext;
import com.irvinsegura.routeplanner.dispatch.application.DriverActionService;
import com.irvinsegura.routeplanner.dispatch.application.DriverChatService.DriverChat;
import com.irvinsegura.routeplanner.dispatch.application.DriverChatService;
import com.irvinsegura.routeplanner.dispatch.application.DriverDayService;
import com.irvinsegura.routeplanner.dispatch.application.IncidentThreadService;
import com.irvinsegura.routeplanner.dispatch.application.ProofService;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.identity.DriverClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The driver app's API. Only drivers reach /api/v1/driver/** (see the security configuration), and every call acts on
 * the driver of the token.
 */
@RestController
@Tag(name = "Driver app")
@SecurityRequirement(name = "bearerAuth")
class DriverController {

    private final DriverDayService driverDays;
    private final ProofService proofs;
    private final DriverActionService actions;
    private final IncidentThreadService threads;
    private final DriverChatService chats;

    DriverController(DriverDayService driverDays, ProofService proofs, DriverActionService actions,
            IncidentThreadService threads, DriverChatService chats) {
        this.driverDays = driverDays;
        this.proofs = proofs;
        this.actions = actions;
        this.threads = threads;
        this.chats = chats;
    }

    @GetMapping("/api/v1/driver/messages")
    @Operation(summary = "Today's general conversation with the office, oldest message first")
    DriverChat messages(@AuthenticationPrincipal Jwt jwt) {
        return chats.today(driverOf(jwt).driverId());
    }

    @PostMapping("/api/v1/driver/messages")
    @Operation(summary = "Write to the office about anything of the day",
            description = "The phone gives the message its id, so sending it again does not repeat it")
    DriverChat postMessage(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MessageRequest request) {
        return chats.postFromDriver(driverOf(jwt).driverId(), request.id(), request.body());
    }

    @GetMapping("/api/v1/driver/routes/today")
    @Operation(summary = "Today's route with every stop, and the rules the app enforces offline")
    DriverDay today(@AuthenticationPrincipal Jwt jwt) {
        return driverDays.today(driverOf(jwt).driverId());
    }

    @GetMapping("/api/v1/driver/routes/history")
    @Operation(summary = "The driver's last routes before today, latest first, with how each one went")
    List<RouteSummary> history(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "14") @Min(1) @Max(DriverDayService.MAX_HISTORY) int days) {
        return driverDays.history(driverOf(jwt).driverId(), days);
    }

    @PostMapping("/api/v1/driver/actions:batch")
    @Operation(summary = "Apply queued actions once each, by the id the phone gave them",
            description = "Each result is APPLIED, DUPLICATE (sent before), REJECTED (never applies, see code) or "
                    + "RETRY (not recorded; send it again later, e.g. after uploading its photos)")
    BatchResponse batch(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BatchRequest request) {
        return new BatchResponse(actions.apply(driverOf(jwt), request.actions()));
    }

    @PutMapping("/api/v1/driver/files/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Upload a photo or signature (JPEG, PNG or WebP, up to 4 MB) under the phone's own id")
    void upload(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID fileId,
            @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType, @RequestBody byte[] content) {
        proofs.upload(driverOf(jwt).driverId(), fileId, contentType, content);
    }

    @GetMapping("/api/v1/driver/incidents")
    @Operation(summary = "The incidents the driver reported today, newest first, each with its conversation")
    List<DriverIncident> incidents(@AuthenticationPrincipal Jwt jwt) {
        return threads.today(driverOf(jwt).driverId());
    }

    @PostMapping("/api/v1/driver/incidents/{id}/messages")
    @Operation(summary = "Write to the office about one of the driver's incidents",
            description = "The phone gives the message its id, so sending it again does not repeat it")
    DriverIncident post(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody MessageRequest request) {
        return threads.postFromDriver(driverOf(jwt).driverId(), id, request.id(), request.body());
    }

    record MessageRequest(@NotNull UUID id, @NotNull @Size(max = IncidentMessage.MAX_BODY) String body) {
    }

    static DriverContext driverOf(Jwt jwt) {
        return new DriverContext(UUID.fromString(jwt.getSubject()),
                UUID.fromString(jwt.getClaimAsString(DriverClaims.DEVICE)));
    }

    record BatchRequest(@NotNull @Size(max = DriverActionService.MAX_BATCH) List<@NotNull DriverAction> actions) {
    }

    record BatchResponse(List<ActionResult> results) {
    }
}
