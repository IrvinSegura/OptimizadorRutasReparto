package com.irvinsegura.routeplanner.sales.web;

import com.irvinsegura.routeplanner.sales.application.PresalesService;
import com.irvinsegura.routeplanner.sales.application.PresalesService.ActionResult;
import com.irvinsegura.routeplanner.sales.application.PresalesService.ActionType;
import com.irvinsegura.routeplanner.sales.application.PresalesService.RepDay;
import com.irvinsegura.routeplanner.sales.application.PresalesService.SalesAction;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sales mode of the driver app. Only drivers reach /api/v1/driver/** (see the security configuration); every call
 * acts on the rep of the token, and one who is not a rep gets 404.
 */
@RestController
@Tag(name = "Driver app")
@SecurityRequirement(name = "bearerAuth")
class SalesRepController {

    private final PresalesService presales;

    SalesRepController(PresalesService presales) {
        this.presales = presales;
    }

    @GetMapping("/api/v1/driver/sales/today")
    @Operation(summary = "Today's stores to visit, in order, with what each will probably order")
    RepDay today(@AuthenticationPrincipal Jwt jwt) {
        return presales.today(repOf(jwt));
    }

    @PostMapping("/api/v1/driver/sales/actions:batch")
    @Operation(summary = "Orders taken and visits without order, as queued on the phone; safe to send again")
    BatchResponse record(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BatchRequest request) {
        return new BatchResponse(presales.record(repOf(jwt), request.actions().stream()
                .map(action -> new SalesAction(action.id(), action.visitId(), action.type(), action.quantities(),
                        action.amountDueCents(), action.notes(), action.reason()))
                .toList()));
    }

    private static UUID repOf(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record BatchRequest(@NotNull @Size(max = PresalesService.MAX_BATCH) List<@NotNull @Valid ActionRequest> actions) {
    }

    record ActionRequest(@NotNull UUID id, @NotNull UUID visitId, @NotNull ActionType type,
            @Size(max = 4) List<Long> quantities, Long amountDueCents, @Size(max = 500) String notes,
            @Size(max = 200) String reason) {
    }

    record BatchResponse(List<ActionResult> results) {
    }
}
