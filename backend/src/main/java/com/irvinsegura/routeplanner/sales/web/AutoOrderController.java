package com.irvinsegura.routeplanner.sales.web;

import com.irvinsegura.routeplanner.sales.application.AutoOrderService;
import com.irvinsegura.routeplanner.sales.application.AutoOrderService.DayView;
import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderSettings;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Auto-orders in the panel: when stores get their suggested order, and how they answered.
 */
@RestController
@Tag(name = "Sales")
@SecurityRequirement(name = "bearerAuth")
class AutoOrderController {

    private final AutoOrderService autoOrders;

    AutoOrderController(AutoOrderService autoOrders) {
        this.autoOrders = autoOrders;
    }

    @GetMapping("/api/v1/sales/auto-orders")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The suggested orders of a delivery day (the next one if not given) and the stores' answers")
    DayView day(@RequestParam(required = false) LocalDate date) {
        return autoOrders.day(date);
    }

    @GetMapping("/api/v1/sales/auto-orders/settings")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Whether stores get their suggested order, when, and from which confidence")
    AutoOrderSettings settings() {
        return autoOrders.settings();
    }

    @PutMapping("/api/v1/sales/auto-orders/settings")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Turn auto-orders on or off and choose when they go out and until when stores answer")
    AutoOrderSettings saveSettings(@Valid @RequestBody SettingsRequest request) {
        return autoOrders.saveSettings(new AutoOrderSettings(request.enabled(), request.sendAt(), request.respondBy(),
                request.minConfidence()));
    }

    @PostMapping("/api/v1/sales/auto-orders:send")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Send the next delivery day's suggested orders now; stores that already have one are left "
            + "alone")
    SendResult send() {
        return new SendResult(autoOrders.sendNow());
    }

    record SettingsRequest(boolean enabled, @NotNull LocalTime sendAt, @NotNull LocalTime respondBy,
            @NotNull String minConfidence) {
    }

    record SendResult(int sent) {
    }
}
