package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.BreakEnded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.BreakStarted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.CashCounted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentMessagePosted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentReported;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentResolved;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RouteCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopNoteAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.VehicleChecked;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Builds a route's facts again whenever something that reports count changes on it, after dispatch commits. A
 * refresh lost here (the instance stopped) is made up by the nightly one.
 */
@Component
class RouteFactsListener {

    private static final Logger log = LoggerFactory.getLogger(RouteFactsListener.class);

    private final FactRefresher refresher;
    private final TrafficLearningService traffic;

    RouteFactsListener(FactRefresher refresher, TrafficLearningService traffic) {
        this.refresher = refresher;
        this.traffic = traffic;
    }

    @Async
    @TransactionalEventListener
    void on(DispatchEvent event) {
        List<UUID> routes = switch (event) {
            // Talk, notes, breaks, incidents, the vehicle check and the cash count change nothing reports count
            case IncidentMessagePosted e -> List.of();
            case StopNoteAdded e -> List.of();
            case BreakStarted e -> List.of();
            case BreakEnded e -> List.of();
            case IncidentReported e -> List.of();
            case IncidentResolved e -> List.of();
            case CashCounted e -> List.of();
            case VehicleChecked e -> List.of();
            case StopReassigned e -> List.of(e.routeId(), e.fromRouteId());
            default -> List.of(event.routeId());
        };
        if (routes.isEmpty()) {
            return;
        }
        TenantContext.runAs(event.organizationId(), () -> routes.forEach(routeId -> {
            try {
                refresher.refreshRoute(routeId);
            } catch (RuntimeException e) {
                log.warn("Could not refresh the report facts of route {}", routeId, e);
            }
        }));
        // A finished route has driven all its legs: they are what traffic is learned from
        if (event instanceof RouteCompleted) {
            TenantContext.runAs(event.organizationId(), () -> {
                try {
                    traffic.observeRoute(event.routeId());
                } catch (RuntimeException e) {
                    log.warn("Could not keep the legs of route {}", event.routeId(), e);
                }
            });
        }
    }
}
