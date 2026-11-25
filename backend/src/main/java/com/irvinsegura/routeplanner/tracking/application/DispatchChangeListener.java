package com.irvinsegura.routeplanner.tracking.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.BreakEnded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.BreakStarted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.CashCounted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentMessagePosted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentReported;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentResolved;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RouteCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RouteStarted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RoutesCreated;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopArrived;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCancelled;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopFailed;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopNoteAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopsResequenced;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.VehicleChecked;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopSkipped;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.RouteActivity;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.LiveUpdate;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.RouteChange;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Every change on a route reaches the dispatchers watching the day, and a change in what is left to visit refreshes
 * the route's arrival estimates. Runs after dispatch commits; the organization is bound before any transaction.
 */
@Component
class DispatchChangeListener {

    private final TrackingService tracking;
    private final ApplicationEventPublisher events;

    DispatchChangeListener(TrackingService tracking, ApplicationEventPublisher events) {
        this.tracking = tracking;
        this.events = events;
    }

    @Async
    @TransactionalEventListener
    void on(DispatchEvent event) {
        TenantContext.runAs(event.organizationId(), () -> {
            events.publishEvent(LiveUpdate.route(event.organizationId(), event.serviceDate(),
                    new RouteChange(event.routeId(), event.getClass().getSimpleName(), stopOf(event))));
            events.publishEvent(new RouteActivity(event.organizationId(), event.routeId()));
            routesToEstimate(event).forEach(tracking::refreshEtas);
        });
    }

    private static UUID stopOf(DispatchEvent event) {
        return switch (event) {
            case StopArrived e -> e.stopId();
            case StopCompleted e -> e.stopId();
            case StopFailed e -> e.stopId();
            case StopSkipped e -> e.stopId();
            case StopReassigned e -> e.stopId();
            case StopAdded e -> e.stopId();
            case StopsResequenced e -> null;
            case StopCancelled e -> e.stopId();
            case StopNoteAdded e -> e.stopId();
            case BreakStarted e -> null;
            case BreakEnded e -> null;
            case RoutesCreated e -> null;
            case RouteStarted e -> null;
            case RouteCompleted e -> null;
            case IncidentReported e -> null;
            case IncidentResolved e -> null;
            case IncidentMessagePosted e -> null;
            case CashCounted e -> null;
            case VehicleChecked e -> null;
        };
    }

    private static List<UUID> routesToEstimate(DispatchEvent event) {
        return switch (event) {
            case StopReassigned e -> List.of(e.routeId(), e.fromRouteId());
            case StopAdded e -> List.of(e.routeId());
            case StopsResequenced e -> List.of(e.routeId());
            case RouteStarted e -> List.of(e.routeId());
            case RouteCompleted e -> List.of(e.routeId());
            case StopArrived e -> List.of(e.routeId());
            case StopCompleted e -> List.of(e.routeId());
            case StopFailed e -> List.of(e.routeId());
            case StopSkipped e -> List.of(e.routeId());
            case StopCancelled e -> List.of(e.routeId());
            // Back on the road: every estimate moves by the time spent stopped
            case BreakEnded e -> List.of(e.routeId());
            case BreakStarted e -> List.of();
            case StopNoteAdded e -> List.of();
            case RoutesCreated e -> List.of();
            case IncidentReported e -> List.of();
            case IncidentResolved e -> List.of();
            case IncidentMessagePosted e -> List.of();
            case CashCounted e -> List.of();
            case VehicleChecked e -> List.of();
        };
    }
}
