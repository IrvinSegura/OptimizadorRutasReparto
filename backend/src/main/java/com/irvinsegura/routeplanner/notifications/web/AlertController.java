package com.irvinsegura.routeplanner.notifications.web;

import com.irvinsegura.routeplanner.notifications.application.AlertService;
import com.irvinsegura.routeplanner.notifications.application.CustomerRequestInboxService;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.AlertView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.CustomerRequestView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.ReplyView;
import com.irvinsegura.routeplanner.notifications.application.RequestReplyService;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Late stops, detours, deliveries away from the customer and failed stops, for the dispatchers.
 */
@RestController
@Tag(name = "Alerts")
@SecurityRequirement(name = "bearerAuth")
class AlertController {

    private final AlertService alerts;
    private final RequestReplyService replies;
    private final CustomerRequestInboxService inbox;

    AlertController(AlertService alerts, RequestReplyService replies, CustomerRequestInboxService inbox) {
        this.alerts = alerts;
        this.replies = replies;
        this.inbox = inbox;
    }

    @GetMapping("/api/v1/alerts")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The alerts of a day, newest first")
    List<AlertView> day(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return alerts.onDay(date);
    }

    @PostMapping("/api/v1/alerts/{id}/acknowledgement")
    @PreAuthorize(AccessRules.PLAN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark an alert as seen; acknowledging it again changes nothing")
    void acknowledge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        alerts.acknowledge(id, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/v1/customer-requests")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "What customers asked or reported about the deliveries of those days, newest first",
            description = "At most " + CustomerRequestInboxService.MAX_INBOX_DAYS + " days, both included")
    List<CustomerRequestView> requests(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return inbox.between(from, to);
    }

    @PostMapping("/api/v1/customer-requests/{id}/reply")
    @PreAuthorize(AccessRules.PLAN)
    @Operation(summary = "Answer what a customer asked or reported from the tracking page",
            description = "Once per request. The answer goes to the customer by WhatsApp or email and shows on their "
                    + "page; the request's alert counts as seen. No channels in the response means the customer has "
                    + "neither: call them")
    ReplyView reply(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody ReplyRequest request) {
        return replies.reply(id, UUID.fromString(jwt.getSubject()), request.reply());
    }

    record ReplyRequest(@NotBlank @Size(max = CustomerRequest.MAX_REPLY) String reply) {
    }
}
