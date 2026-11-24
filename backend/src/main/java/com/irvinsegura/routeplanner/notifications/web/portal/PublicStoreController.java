package com.irvinsegura.routeplanner.notifications.web.portal;

import com.irvinsegura.routeplanner.notifications.StoreOrders.StoreOffer;
import com.irvinsegura.routeplanner.notifications.application.portal.StorePortalService;
import com.irvinsegura.routeplanner.notifications.application.portal.StorePortalService.StoreView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The store's own page. Public: the token in the path is the credential. Reporting a problem goes through the
 * delivery's own tracking link, which the page lists.
 */
@RestController
@RequestMapping("/api/v1/public/store/{token}")
@Tag(name = "Public tracking")
class PublicStoreController {

    private final StorePortalService portal;

    PublicStoreController(StorePortalService portal) {
        this.portal = portal;
    }

    @GetMapping
    @Operation(summary = "The store's suggested order, what is coming and what came lately")
    ResponseEntity<StoreView> view(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(portal.view(token));
    }

    @PostMapping("/auto-orders/{offerId}/confirm")
    @Operation(summary = "Confirm the suggested order, with the same or other quantities, while it is open")
    StoreOffer confirm(@PathVariable String token, @PathVariable UUID offerId,
            @Valid @RequestBody ConfirmRequest request) {
        return portal.confirm(token, offerId, request.quantities());
    }

    @PostMapping("/auto-orders/{offerId}/decline")
    @Operation(summary = "Not this time: no order that day, and the one confirmed before is cancelled")
    StoreOffer decline(@PathVariable String token, @PathVariable UUID offerId) {
        return portal.decline(token, offerId);
    }

    record ConfirmRequest(@NotNull @Size(min = 1, max = 5) List<Long> quantities) {
    }
}
