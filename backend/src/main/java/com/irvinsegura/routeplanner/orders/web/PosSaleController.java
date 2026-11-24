package com.irvinsegura.routeplanner.orders.web;

import com.irvinsegura.routeplanner.orders.application.OrderView;
import com.irvinsegura.routeplanner.orders.application.PosSaleService;
import com.irvinsegura.routeplanner.orders.application.PosSaleService.PosItem;
import com.irvinsegura.routeplanner.orders.application.PosSaleService.PosSale;
import com.irvinsegura.routeplanner.orders.application.PosSaleService.Received;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where the point of sale sends its sales with delivery, with an API key scoped {@code orders:write}. Under
 * {@code /orders} so the same scope opens it.
 */
@RestController
@Tag(name = "Point of sale")
@SecurityRequirement(name = "apiKey")
class PosSaleController {

    private final PosSaleService sales;

    PosSaleController(PosSaleService sales) {
        this.sales = sales;
    }

    @PostMapping("/api/v1/orders/pos-sales")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "Turn a POS sale with delivery into an order",
            description = "201 with the new order; 200 with the same order when the folio already arrived, so the POS "
                    + "can resend a sale it is unsure about")
    ResponseEntity<OrderView> receive(@Valid @RequestBody SaleRequest request) {
        Received received = sales.receive(request.toSale());
        return ResponseEntity.status(received.created() ? HttpStatus.CREATED : HttpStatus.OK).body(received.order());
    }

    @PostMapping("/api/v1/orders/pos-sales/{folio}/cancel")
    @PreAuthorize(AccessRules.PLAN_ORDERS)
    @Operation(summary = "The POS cancelled the sale: cancel its order, unless it is already on its way")
    OrderView cancel(@PathVariable @Size(max = 55) String folio,
            @Valid @RequestBody(required = false) CancelSaleRequest request) {
        return sales.cancel(folio, request == null ? null : request.reason());
    }

    /**
     * @param total in the organization's currency, with cents ({@code 1250.50})
     */
    record SaleRequest(
            @NotBlank @Size(max = 55) String folio,
            @NotBlank @Size(max = 40) String customerCode,
            @NotNull LocalDate deliveryDate,
            @NotEmpty @Size(max = 500) List<@Valid @NotNull ItemRequest> items,
            @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal total,
            boolean collectOnDelivery,
            @Size(max = 300) String notes) {

        PosSale toSale() {
            return new PosSale(folio, customerCode, deliveryDate,
                    items.stream().map(ItemRequest::toItem).toList(), total, collectOnDelivery, notes);
        }
    }

    record ItemRequest(
            @Size(max = 60) String sku,
            @Size(max = 120) String description,
            @NotNull @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal quantity,
            @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal unitWeightKg,
            @DecimalMin("0") @Digits(integer = 12, fraction = 6) BigDecimal unitVolumeM3,
            @PositiveOrZero Integer boxes) {

        PosItem toItem() {
            return new PosItem(sku, description, quantity, unitWeightKg, unitVolumeM3, boxes);
        }
    }

    record CancelSaleRequest(@Size(max = 200) String reason) {
    }
}
