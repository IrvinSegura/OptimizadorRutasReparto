package com.irvinsegura.routeplanner.notifications.web.portal;

import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicRating;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicRequest;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicStopView;
import com.irvinsegura.routeplanner.notifications.application.portal.PublicTrackingService;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DeliveryRating;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The customer's tracking page. Public: the token in the path is the credential.
 */
@RestController
@RequestMapping("/api/v1/public/track/{token}")
@Tag(name = "Public tracking")
class PublicTrackingController {

    private final PublicTrackingService tracking;
    private final PublicTrackingHub hub;

    PublicTrackingController(PublicTrackingService tracking, PublicTrackingHub hub) {
        this.tracking = tracking;
        this.hub = hub;
    }

    @GetMapping
    @Operation(summary = "The customer's stop: status, estimate, the truck while it is coming here, and the rating")
    ResponseEntity<PublicStopView> view(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tracking.view(token));
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Server-sent events: 'ready' on connect, then 'changed' whenever the stop may look "
            + "different; the page reads it again")
    SseEmitter events(@PathVariable String token) {
        return hub.subscribe(tracking.resolve(token).routeId());
    }

    @PostMapping("/rating")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Rate the delivery once it is done, once")
    PublicRating rate(@PathVariable String token, @Valid @RequestBody RatingRequest request) {
        return tracking.rate(token, request.score(), request.comment());
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Tell the office: nobody will be there, another day, how to deliver, or a problem with "
            + "what was delivered")
    PublicRequest request(@PathVariable String token, @Valid @RequestBody CustomerRequestBody request) {
        return tracking.request(token, request.kind(), request.message(), request.preferredDate());
    }

    @PostMapping("/unsubscribe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Stop the email notices to this customer; the link keeps working")
    void unsubscribe(@PathVariable String token) {
        tracking.unsubscribe(token);
    }

    record CustomerRequestBody(CustomerRequest.Kind kind, @Size(max = CustomerRequest.MAX_MESSAGE) String message,
            LocalDate preferredDate) {
    }

    record RatingRequest(@Min(1) @Max(5) int score, @Size(max = DeliveryRating.MAX_COMMENT) String comment) {
    }
}
