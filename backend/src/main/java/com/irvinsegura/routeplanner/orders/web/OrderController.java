package com.irvinsegura.routeplanner.orders.web;

import com.irvinsegura.routeplanner.orders.application.OrderImportService;
import com.irvinsegura.routeplanner.orders.application.OrderService;
import com.irvinsegura.routeplanner.orders.application.OrderService.OrderCommand;
import com.irvinsegura.routeplanner.orders.application.OrderView;
import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderPriority;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(name = "Orders")
@SecurityRequirement(name = "bearerAuth")
class OrderController {

    private final OrderService orders;
    private final OrderImportService imports;

    OrderController(OrderService orders, OrderImportService imports) {
        this.orders = orders;
        this.imports = imports;
    }

    @GetMapping("/api/v1/orders")
    @PreAuthorize(AccessRules.VIEW_ORDERS)
    @Operation(summary = "Orders by date (newest first), optionally of one day, status or customer",
            description = "q finds orders whose reference contains it, or whose customer's name or code has every word")
    PageResult<OrderView> search(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int size) {
        return orders.search(date, status, customerId, q, page, size);
    }

    @GetMapping("/api/v1/orders/{id}")
    @PreAuthorize(AccessRules.VIEW_ORDERS)
    @Operation(summary = "An order with its customer and location")
    OrderView get(@PathVariable UUID id) {
        return orders.get(id);
    }

    @PostMapping("/api/v1/orders")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Capture an order for a customer location, or for a customer code's main location")
    OrderView create(@Valid @RequestBody OrderRequest request) {
        return orders.create(request.toCommand());
    }

    @PutMapping("/api/v1/orders/{id}")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "Change a pending order; send the version you edited to avoid overwriting another change")
    OrderView update(@PathVariable UUID id, @Valid @RequestBody OrderRequest request) {
        return orders.update(id, request.toCommand(), request.version());
    }

    @PostMapping("/api/v1/orders/{id}/cancel")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "Cancel a pending or planned order")
    OrderView cancel(@PathVariable UUID id, @Valid @RequestBody(required = false) CancelRequest request) {
        return orders.cancel(id, request == null ? null : request.reason());
    }

    @PostMapping("/api/v1/orders/{id}/reschedule")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "Move a pending or failed order to another day, as pending")
    OrderView reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest request) {
        return orders.reschedule(id, request.serviceDate(), request.reason());
    }

    @PostMapping(path = "/api/v1/orders/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "Import orders from CSV or Excel; dryRun=true checks the file without saving",
            description = "Any row with errors saves nothing, unless skipInvalid=true: then the good rows are saved")
    ImportReport importFile(@RequestPart("file") MultipartFile file,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate serviceDate,
            @RequestParam(defaultValue = "false") boolean dryRun,
            @RequestParam(defaultValue = "false") boolean skipInvalid) throws IOException {
        return imports.importFile(file.getOriginalFilename(), file.getBytes(), serviceDate, dryRun, skipInvalid);
    }

    /**
     * @param demand per capacity dimension of the organization, in base units (g, cm3, pieces)
     * @param version on edits, the version that was read
     */
    record OrderRequest(
            @Size(max = 60) String externalRef,
            UUID customerId,
            UUID locationId,
            @Size(max = 40) String customerCode,
            @NotNull LocalDate serviceDate,
            OrderKind kind,
            OrderPriority priority,
            @Size(max = 4) List<@NotNull @PositiveOrZero Long> demand,
            @Size(max = 4) List<@NotNull @PositiveOrZero Long> pickup,
            LocalTime windowOpens,
            LocalTime windowCloses,
            Set<VehicleSkill> requiredSkills,
            @PositiveOrZero Long amountDueCents,
            @Size(max = 500) String notes,
            Integer version) {

        OrderCommand toCommand() {
            if ((windowOpens == null) != (windowCloses == null)) {
                throw new InvalidOrderException("Give both ends of the window, or neither");
            }
            TimeWindow window = windowOpens == null ? null : new TimeWindow(windowOpens, windowCloses);
            return new OrderCommand(externalRef, customerId, locationId, customerCode, serviceDate, kind, priority,
                    demand, pickup, window, requiredSkills, amountDueCents, notes);
        }
    }

    record CancelRequest(@Size(max = 200) String reason) {
    }

    record RescheduleRequest(@NotNull LocalDate serviceDate, @Size(max = 200) String reason) {
    }
}
