package com.irvinsegura.routeplanner.notifications.web.portal;

import com.irvinsegura.routeplanner.notifications.application.portal.StorePortalService;
import com.irvinsegura.routeplanner.notifications.application.portal.StorePortalService.SharedLink;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The store's own link, for the office to send it by hand.
 */
@RestController
@Tag(name = "Notifications")
@SecurityRequirement(name = "bearerAuth")
class StoreLinkController {

    private final StorePortalService portal;

    StoreLinkController(StorePortalService portal) {
        this.portal = portal;
    }

    @PostMapping("/api/v1/notifications/store-links/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "The store's link (the same one its notices carry), valid for 60 more days")
    SharedLink share(@PathVariable UUID locationId) {
        return portal.shareLink(locationId);
    }

    @DeleteMapping("/api/v1/notifications/store-links/{locationId}")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "End the store's link at once; its next notice or share carries a new one")
    void revoke(@PathVariable UUID locationId) {
        portal.revokeLink(locationId);
    }
}
