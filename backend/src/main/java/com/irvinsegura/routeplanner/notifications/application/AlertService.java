package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RouteCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopArrived;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCancelled;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopFailed;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.VehicleChecked;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.AlertView;
import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.AlertNotFoundException;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.port.AlertRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.TrackingAlert;
import com.irvinsegura.routeplanner.tracking.TrackingAlert.StopRunningLate;
import com.irvinsegura.routeplanner.tracking.TrackingAlert.VehicleOffRoute;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns what happens on the street into alerts for the dispatchers, each raised once, and queues each new one for the
 * dispatcher's WhatsApp or email when the organization gave one. The organization must be bound.
 */
@Service
public class AlertService {

    private final AlertRepository alerts;
    private final CustomerFeedbackRepository feedback;
    private final DispatchQueries dispatch;
    private final Organizations organizations;
    private final DispatcherNotices dispatchers;
    private final Clock clock;

    AlertService(AlertRepository alerts, CustomerFeedbackRepository feedback, DispatchQueries dispatch,
            Organizations organizations, DispatcherNotices dispatchers, Clock clock) {
        this.alerts = alerts;
        this.feedback = feedback;
        this.dispatch = dispatch;
        this.organizations = organizations;
        this.dispatchers = dispatchers;
        this.clock = clock;
    }

    /**
     * Raises the alert unless it was raised before, and queues it for the dispatcher away from the panel.
     *
     * @return how many notices were queued for the dispatcher
     */
    @Transactional
    public int raise(DispatchAlert alert) {
        return alerts.raiseIfAbsent(alert) ? dispatchers.queueFor(alert) : 0;
    }

    /**
     * A failed stop, or a delivery recorded away from the customer. A stop the truck reached or closed, and a route
     * that ended, close the delays and detours raised about them: there is nothing left to watch.
     *
     * @return how many notices were queued for the dispatcher
     */
    @Transactional
    public int raiseFor(DispatchEvent event) {
        Instant now = clock.instant();
        int[] queued = {0};
        switch (event) {
            case StopFailed e -> {
                alerts.resolveForStop(e.stopId(), now);
                if (e.byOffice()) {
                    return 0;
                }
                withStop(e.routeId(), e.stopId(), (route, stop) -> queued[0] +=
                        raise(DispatchAlert.stopFailed(Ids.newId(), e.serviceDate(), route.id(),
                                stop.id(), route.vehicleName(), stop.customerName(), e.reason(), now)));
            }
            case StopCompleted e -> {
                alerts.resolveForStop(e.stopId(), now);
                if (e.outsideGeofence()) {
                    withStop(e.routeId(), e.stopId(), (route, stop) -> queued[0] +=
                            raise(DispatchAlert.outsideGeofence(Ids.newId(), e.serviceDate(),
                                    route.id(), stop.id(), route.vehicleName(), stop.customerName(), null, now)));
                }
            }
            case StopArrived e -> alerts.resolveForStop(e.stopId(), now);
            case StopCancelled e -> alerts.resolveForStop(e.stopId(), now);
            // Another truck goes now: the old estimate and path say nothing about it
            case StopReassigned e -> alerts.resolveForStop(e.stopId(), now);
            case RouteCompleted e -> alerts.resolveForRoute(e.routeId(), now);
            case VehicleChecked e -> {
                if (!e.failedItems().isEmpty()) {
                    dispatch.route(e.routeId()).ifPresent(route -> queued[0] += raise(DispatchAlert.vehicleCheck(
                            Ids.newId(), e.serviceDate(), route.id(), route.vehicleName(), e.failedItems(), e.notes(),
                            now)));
                }
            }
            default -> {
            }
        }
        return queued[0];
    }

    /**
     * A late stop, or a truck off its path.
     *
     * @return how many notices were queued for the dispatcher
     */
    @Transactional
    public int raiseFor(TrackingAlert alert) {
        Optional<TrackedRoute> found = dispatch.route(alert.routeId());
        if (found.isEmpty()) {
            return 0;
        }
        TrackedRoute route = found.get();
        return switch (alert) {
            // Estimates are computed before the listener runs: the stop may have closed in between
            case StopRunningLate late -> stop(route, late.stopId())
                    .filter(stop -> "STARTED".equals(route.status()) && stillOnTheWay(stop))
                    .map(stop -> raise(
                    DispatchAlert.runningLate(Ids.newId(), late.serviceDate(), route.id(), stop.id(),
                            route.vehicleName(), stop.customerName(), minutesLate(late.eta(), stop,
                                    late.serviceDate()), clock.instant())))
                    .orElse(0);
            case VehicleOffRoute detour -> raise(DispatchAlert.offRoute(Ids.newId(),
                    detour.serviceDate(), route.id(), detour.nextStopId(), route.vehicleName(),
                    detour.nextStopId() == null ? null
                            : stop(route, detour.nextStopId()).map(TrackedStop::customerName).orElse(null),
                    detour.distanceMeters(), clock.instant()));
        };
    }

    /**
     * The day's alerts, newest first. Delays and detours about stops that closed meanwhile (an event that arrived
     * out of order, or one handled before alerts closed by themselves) are closed on the way.
     */
    @Transactional
    public List<AlertView> onDay(LocalDate date) {
        List<DispatchAlert> day = closeStale(alerts.onDay(date), date);
        Map<UUID, CustomerRequest> requests = feedback.requests(day.stream().map(DispatchAlert::requestId)
                .filter(Objects::nonNull).toList());
        return day.stream()
                .map(alert -> AlertView.of(alert, alert.requestId() == null ? null : requests.get(alert.requestId())))
                .toList();
    }

    @Transactional
    public void acknowledge(UUID alertId, UUID userId) {
        if (!alerts.acknowledge(alertId, userId, clock.instant())) {
            throw new AlertNotFoundException(alertId);
        }
    }

    private List<DispatchAlert> closeStale(List<DispatchAlert> day, LocalDate date) {
        if (day.stream().noneMatch(alert -> alert.closesWithStop() && alert.resolvedAt() == null)) {
            return day;
        }
        Map<UUID, TrackedRoute> routes = dispatch.routesOn(date).stream()
                .collect(java.util.stream.Collectors.toMap(TrackedRoute::id, route -> route));
        List<UUID> stale = day.stream()
                .filter(alert -> alert.closesWithStop() && alert.resolvedAt() == null)
                .filter(alert -> {
                    TrackedRoute route = routes.get(alert.routeId());
                    if (route == null || !"STARTED".equals(route.status())) {
                        return true;
                    }
                    // A detour on the way back to the depot has no stop
                    return alert.stopId() != null && stop(route, alert.stopId()).filter(AlertService::stillOnTheWay)
                            .isEmpty();
                })
                .map(DispatchAlert::id)
                .toList();
        if (stale.isEmpty()) {
            return day;
        }
        alerts.resolve(stale, clock.instant());
        return alerts.onDay(date);
    }

    // Open and not reached yet: a stop the driver is at, or closed, has nothing left to be late for
    private static boolean stillOnTheWay(TrackedStop stop) {
        return stop.open() && stop.arrivedAt() == null;
    }

    // How far past the close of the customer's last window the truck arrives; at least a minute
    private int minutesLate(Instant eta, TrackedStop stop, LocalDate serviceDate) {
        ZoneId zone = organizations.operatingSettings(TenantContext.requireOrganizationId()).timeZone();
        return stop.windows().stream()
                .map(TimeWindow::closes)
                .max(Comparator.naturalOrder())
                .map(closes -> serviceDate.atTime(closes).atZone(zone).toInstant())
                .map(closes -> (int) Math.max(1, Duration.between(closes, eta).toMinutes()))
                .orElse(1);
    }

    private void withStop(UUID routeId, UUID stopId, java.util.function.BiConsumer<TrackedRoute, TrackedStop> raise) {
        dispatch.route(routeId).ifPresent(route -> stop(route, stopId).ifPresent(stop -> raise.accept(route, stop)));
    }

    private static Optional<TrackedStop> stop(TrackedRoute route, UUID stopId) {
        return route.stops().stream().filter(stop -> stop.id().equals(stopId)).findFirst();
    }
}
