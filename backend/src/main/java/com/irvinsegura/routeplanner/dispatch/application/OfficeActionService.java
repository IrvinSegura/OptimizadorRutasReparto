package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.StopView;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.FailureReason;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.orders.OrderExecution;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the office changes on routes already on the street: moving a stop to another route, recording how a stop went
 * when the driver could not, taking a stop off its route and closing a route the driver left open.
 */
@Service
public class OfficeActionService {

    private final DispatchRepository dispatch;
    private final OrderExecution orders;
    private final RouteQueryService routes;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    OfficeActionService(DispatchRepository dispatch, OrderExecution orders, RouteQueryService routes,
            ApplicationEventPublisher events, Clock clock) {
        this.dispatch = dispatch;
        this.orders = orders;
        this.routes = routes;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Moves a stop nobody has reached yet to the end of another route of the same day. If the driver of the old
     * route still tries to deliver it from an offline queue, that action is rejected.
     */
    @Transactional
    public StopView reassign(UUID stopId, UUID targetRouteId) {
        Stop current = dispatch.findStop(stopId).orElseThrow(StopNotFoundException::new);
        UUID sourceRouteId = current.routeId();
        if (sourceRouteId.equals(targetRouteId)) {
            throw new InvalidDispatchException("The stop is already on that route");
        }
        // Always lock the two routes in the same order, so two moves between them cannot deadlock
        List<UUID> lockOrder = Stream.of(sourceRouteId, targetRouteId).sorted().toList();
        Map<UUID, Route> locked = new HashMap<>();
        for (UUID id : lockOrder) {
            locked.put(id, dispatch.findRouteForUpdate(id).orElseThrow(RouteNotFoundException::new));
        }
        Route source = locked.get(sourceRouteId);
        Route target = locked.get(targetRouteId);
        if (!target.serviceDate().equals(source.serviceDate())) {
            throw new InvalidDispatchException("A stop can only move to a route of the same day");
        }
        if (target.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "That route is already finished");
        }
        Stop stop = dispatch.findStopForUpdate(stopId).orElseThrow(StopNotFoundException::new);
        Stop moved = stop.movedTo(targetRouteId, dispatch.lastSequenceOf(targetRouteId) + 1);
        if (!dispatch.updateStop(moved)) {
            throw new DispatchStateException("STOP_CHANGED", "The stop changed meanwhile; reload and try again");
        }
        dispatch.touchRoute(sourceRouteId);
        dispatch.touchRoute(targetRouteId);
        if (target.status() == RouteStatus.STARTED) {
            orders.markInTransit(moved.orderIds());
        } else {
            orders.markBackInDepot(moved.orderIds());
        }
        events.publishEvent(new DispatchEvent.StopReassigned(TenantContext.requireOrganizationId(), targetRouteId,
                target.serviceDate(), stopId, sourceRouteId));
        return StopView.of(dispatch.findStop(stopId).orElseThrow(), null);
    }

    /**
     * The office records how a stop went when the driver could not (a broken phone, a call to the office): every
     * order delivered in full, or the stop not delivered for a reason. There is no proof; a note on the stop says the
     * office recorded it.
     */
    @Transactional
    public StopView recordOutcome(UUID stopId, boolean delivered, FailureReason reason, String notes) {
        Stop current = dispatch.findStop(stopId).orElseThrow(StopNotFoundException::new);
        Route route = dispatch.findRouteForUpdate(current.routeId()).orElseThrow(RouteNotFoundException::new);
        if (route.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "The route is already finished");
        }
        if (!delivered && reason == null) {
            throw new InvalidDispatchException("Say why the stop was not delivered");
        }
        Stop stop = dispatch.findStopForUpdate(stopId).orElseThrow(StopNotFoundException::new);
        Instant at = clock.instant();
        String note = officeNote(notes);
        if (delivered) {
            Stop done = stop.delivered(at, List.of());
            updateStop(done);
            dispatch.appendStopNote(stopId, note);
            done.orders().forEach(order -> orders.markOutcome(order.orderId(), OrderExecution.Outcome.DELIVERED,
                    "STOP_DELIVERED_BY_OFFICE"));
            events.publishEvent(new DispatchEvent.StopCompleted(TenantContext.requireOrganizationId(), route.id(),
                    route.serviceDate(), stopId, done.status().name(), false));
        } else {
            failByOffice(route, stop, reason, note, at);
        }
        return StopView.of(dispatch.findStop(stopId).orElseThrow(), null);
    }

    /**
     * Ends a route the driver left open (a past day still on the street, a phone that broke): every stop still to
     * visit is closed as not delivered for the reason given (out of time if none), so its orders can be rescheduled,
     * and the route finishes.
     */
    @Transactional
    public RouteSummary closeRoute(UUID routeId, FailureReason reason, String notes) {
        Route route = dispatch.findRouteForUpdate(routeId).orElseThrow(RouteNotFoundException::new);
        if (route.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "The route is already finished");
        }
        Instant at = clock.instant();
        String note = officeNote(notes);
        FailureReason why = reason == null ? FailureReason.OUT_OF_TIME : reason;
        for (Stop stop : dispatch.stopsOf(routeId)) {
            if (stop.status().isOpen()) {
                failByOffice(route, dispatch.findStopForUpdate(stop.id()).orElseThrow(StopNotFoundException::new),
                        why, note, at);
            }
        }
        dispatch.endBreak(routeId, at);
        // Closing each stop bumped the route's version: close the route as it is now, still locked by this transaction
        Route current = dispatch.findRouteForUpdate(routeId).orElseThrow(RouteNotFoundException::new);
        Route closed = current.closedByOffice(at, dispatch.stopsOf(routeId));
        if (!dispatch.updateRoute(closed)) {
            throw new DispatchStateException("ROUTE_CHANGED", "The route changed meanwhile; reload and try again");
        }
        events.publishEvent(new DispatchEvent.RouteCompleted(TenantContext.requireOrganizationId(), routeId,
                route.serviceDate()));
        return routes.routes(route.serviceDate()).stream()
                .filter(summary -> summary.id().equals(routeId))
                .findFirst()
                .orElseThrow(RouteNotFoundException::new);
    }

    /**
     * Takes a stop off its route; its orders can be rescheduled.
     */
    @Transactional
    public StopView cancel(UUID stopId, String reason) {
        Stop current = dispatch.findStop(stopId).orElseThrow(StopNotFoundException::new);
        Route route = dispatch.findRouteForUpdate(current.routeId()).orElseThrow(RouteNotFoundException::new);
        Stop stop = dispatch.findStopForUpdate(stopId).orElseThrow(StopNotFoundException::new);
        Stop cancelled = stop.cancelled(reason);
        if (!dispatch.updateStop(cancelled)) {
            throw new DispatchStateException("STOP_CHANGED", "The stop changed meanwhile; reload and try again");
        }
        dispatch.touchRoute(route.id());
        orders.release(cancelled.orderIds(), "STOP_CANCELLED");
        events.publishEvent(new DispatchEvent.StopCancelled(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), stopId, stop.customerName(), cancelled.orderIds()));
        return StopView.of(dispatch.findStop(stopId).orElseThrow(), null);
    }

    private void failByOffice(Route route, Stop stop, FailureReason reason, String note, Instant at) {
        Stop failed = stop.failed(at, reason, note);
        updateStop(failed);
        failed.orderIds().forEach(orderId -> orders.markOutcome(orderId, OrderExecution.Outcome.FAILED,
                "STOP_FAILED_BY_OFFICE"));
        events.publishEvent(new DispatchEvent.StopFailed(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), stop.id(), reason.name(), true));
    }

    private void updateStop(Stop stop) {
        if (!dispatch.updateStop(stop)) {
            throw new DispatchStateException("STOP_CHANGED", "The stop changed meanwhile; reload and try again");
        }
        dispatch.touchRoute(stop.routeId());
    }

    private static String officeNote(String notes) {
        String clean = notes == null ? "" : notes.strip();
        return clean.isEmpty() ? "Registrado por la oficina" : "Registrado por la oficina: " + clean;
    }
}
