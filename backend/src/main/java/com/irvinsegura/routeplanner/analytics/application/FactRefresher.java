package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.domain.model.Facts;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.Measured;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.Rates;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.RouteFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.StopFact;
import com.irvinsegura.routeplanner.analytics.domain.port.FactRepository;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.RouteOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.StopOutcome;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PlanLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans.ShiftLimits;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.TrackingQueries;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the read model in step with dispatch: a route's facts are built again from scratch each time, so building
 * twice, or out of order, ends the same. The organization must be bound.
 */
@Service
public class FactRefresher {

    private final FactRepository facts;
    private final DispatchQueries dispatch;
    private final TrackingQueries tracking;
    private final PublishedPlans plans;
    private final Organizations organizations;
    private final Clock clock;

    FactRefresher(FactRepository facts, DispatchQueries dispatch, TrackingQueries tracking, PublishedPlans plans,
            Organizations organizations, Clock clock) {
        this.facts = facts;
        this.dispatch = dispatch;
        this.tracking = tracking;
        this.plans = plans;
        this.organizations = organizations;
        this.clock = clock;
    }

    /** Builds the route's facts again, or drops them if the route is gone (its plan was withdrawn). */
    @Transactional
    public void refreshRoute(UUID routeId) {
        // Two events of the same route refresh in parallel; the one that locks second reads the newer route
        facts.lockRoute(routeId);
        Optional<RouteOutcome> outcome = dispatch.outcome(routeId);
        if (outcome.isEmpty()) {
            facts.deleteRoute(routeId);
            return;
        }
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        build(outcome.get(), settings);
    }

    /**
     * The routes of the days to build: all of them, and the facts of routes that no longer exist go away now.
     */
    @Transactional
    public List<UUID> routesOf(LocalDate from, LocalDate to) {
        List<UUID> routes = dispatch.routeIdsBetween(from, to);
        Set<UUID> gone = new HashSet<>(facts.routeIdsBetween(from, to));
        routes.forEach(gone::remove);
        gone.forEach(facts::deleteRoute);
        return routes;
    }

    /** The routes of the days that have no facts yet, such as those finished before reports existed. */
    @Transactional(readOnly = true)
    public List<UUID> missingRoutesOf(LocalDate from, LocalDate to) {
        Set<UUID> built = facts.routeIdsBetween(from, to);
        return dispatch.routeIdsBetween(from, to).stream().filter(id -> !built.contains(id)).toList();
    }

    /** Builds every route of the days in one go; for tests and small periods. */
    @Transactional
    public int refreshDays(LocalDate from, LocalDate to) {
        List<UUID> routes = routesOf(from, to);
        routes.forEach(this::refreshRoute);
        return routes.size();
    }

    private void build(RouteOutcome route, OperatingSettings settings) {
        ZoneId zone = settings.timeZone();
        long midnight = route.serviceDate().atStartOfDay(zone).toEpochSecond();
        PlanLimits limits = plans.limits(route.scenarioId()).orElse(null);
        long tolerance = (limits != null ? limits.windowToleranceMinutes() : settings.windowToleranceMinutes()) * 60L;

        Map<UUID, Instant> firstEtas = tracking.firstEtas(route.stops().stream().map(StopOutcome::id).toList());
        List<StopFact> stops = new ArrayList<>();
        for (StopOutcome stop : route.stops()) {
            stops.add(stopFact(route, stop, midnight, tolerance, firstEtas.get(stop.id())));
        }

        boolean finished = "COMPLETED".equals(route.status());
        // Kilometers count once the route closed: a route on the street has a partial track against a full plan
        Measured driven = finished ? Facts.driven(route.odometerStartKm(), route.odometerEndKm(),
                route.startedAt() == null ? OptionalLong.empty() : tracking.drivenMeters(route.id())) : null;
        long plannedSeconds = Duration.between(route.plannedStart(), route.plannedEnd()).toSeconds();
        Long actualSeconds = finished && route.startedAt() != null && route.completedAt() != null
                ? Duration.between(route.startedAt(), route.completedAt()).toSeconds() : null;
        Long cost = null;
        if (finished) {
            long meters = driven != null ? driven.meters() : route.plannedDistanceMeters();
            long seconds = actualSeconds != null ? actualSeconds : plannedSeconds;
            cost = Facts.cost(meters, seconds, new Rates(settings.vehicleFixedCostCents(), settings.costPerKmCents(),
                    settings.costPerHourCents()));
        }
        ShiftLimits shift = limits == null ? null : limits.shifts().get(route.vehicleId());
        Double utilization = shift == null ? null
                : Facts.utilization(route.stops().stream().map(StopOutcome::delivery).toList(), shift.capacity());
        // Same kilometers as the cost, at what the vehicle gave off per km in its plan
        Long co2 = null;
        if (finished && shift != null && shift.co2GramsPerKm() > 0) {
            long meters = driven != null ? driven.meters() : route.plannedDistanceMeters();
            co2 = meters * shift.co2GramsPerKm() / 1000;
        }

        RouteFact fact = new RouteFact(route.id(), route.serviceDate(), route.vehicleId(), route.vehicleName(),
                route.driverId(), route.driverName(), route.status(), route.stops().size(),
                route.plannedDistanceMeters(), driven == null ? null : driven.meters(),
                driven == null ? null : driven.source(), plannedSeconds, actualSeconds, cost, settings.currency(),
                utilization, co2);
        facts.replace(fact, stops, clock.instant());
    }

    private static StopFact stopFact(RouteOutcome route, StopOutcome stop, long midnight, long tolerance,
            Instant firstEta) {
        Instant arrival = stop.arrivedAt() != null ? stop.arrivedAt() : stop.completedAt();
        boolean delivered = Facts.delivered(stop.status());
        Boolean onTime = delivered && arrival != null
                ? Facts.onTime(arrival.getEpochSecond() - midnight, stop.windows(), tolerance) : null;
        Boolean inFull = delivered ? !stop.shortDelivered() : null;
        Integer delay = arrival == null ? null
                : Math.toIntExact(arrival.getEpochSecond() - stop.plannedArrival().getEpochSecond());
        Integer service = stop.arrivedAt() != null && stop.completedAt() != null
                && !stop.completedAt().isBefore(stop.arrivedAt())
                ? Math.toIntExact(Duration.between(stop.arrivedAt(), stop.completedAt()).toSeconds()) : null;
        return new StopFact(stop.id(), route.id(), route.serviceDate(), route.driverId(), stop.locationId(),
                stop.customerCode(), stop.customerName(), stop.point(), stop.status(), stop.plannedArrival(),
                stop.arrivedAt(), stop.completedAt(), onTime, inFull,
                "FAILED".equals(stop.status()) ? stop.failureReason() : null, delay, stop.serviceSeconds(), service,
                stop.outsideGeofence(), firstEta, Facts.etaError(arrival, firstEta), stop.proofPoint());
    }
}
