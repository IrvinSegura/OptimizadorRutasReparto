package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCancelled;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopNoteAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopsResequenced;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Notes when the office changes a route the driver already has: a stop added, moved in or out, cancelled, or a note
 * for the driver. Runs in the transaction that made the change, so the change and its time are saved together. The
 * driver's "seen" from the phone closes it; until then the monitor shows the change as unseen.
 */
@Component
class RouteChangeTracker {

    private final DispatchRepository dispatch;
    private final Clock clock;

    RouteChangeTracker(DispatchRepository dispatch, Clock clock) {
        this.dispatch = dispatch;
        this.clock = clock;
    }

    @EventListener
    void on(DispatchEvent event) {
        Instant now = clock.instant();
        switch (event) {
            case StopReassigned e -> {
                changed(e.routeId(), now);
                changed(e.fromRouteId(), now);
            }
            case StopAdded e -> changed(e.routeId(), now);
            case StopsResequenced e -> changed(e.routeId(), now);
            case StopCancelled e -> changed(e.routeId(), now);
            case StopNoteAdded e -> changed(e.routeId(), now);
            default -> {
            }
        }
    }

    // A finished route has nobody left to tell
    private void changed(UUID routeId, Instant at) {
        if (routeId == null) {
            return;
        }
        dispatch.findRoute(routeId)
                .filter(route -> route.status() != RouteStatus.COMPLETED)
                .ifPresent(route -> dispatch.routeChanged(route.id(), at));
    }
}
