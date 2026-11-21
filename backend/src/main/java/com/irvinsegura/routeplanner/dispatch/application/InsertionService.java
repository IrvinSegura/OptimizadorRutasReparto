package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Placement;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Timing;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopSnapshot;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.orders.OrderExecution;
import com.irvinsegura.routeplanner.orders.OrderPlanning;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.PlannableOrder;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PlanLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans.ShiftLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Last-minute orders onto routes already published, even on the street: every route of the day is offered with the
 * best place for the new stop and what it costs (time, kilometers, stops made late, capacity, shift), and the
 * dispatcher picks one. The driver hears about the new stop at once.
 */
@Service
public class InsertionService {

    private final DispatchRepository dispatch;
    private final OrderQueries orders;
    private final OrderPlanning orderPlanning;
    private final OrderExecution orderExecution;
    private final CustomerQueries customers;
    private final PublishedPlans plans;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final LegsFirst legsFirst;

    InsertionService(DispatchRepository dispatch, OrderQueries orders, OrderPlanning orderPlanning,
            OrderExecution orderExecution, CustomerQueries customers, PublishedPlans plans,
            TravelMatrixProvider travel, TrafficProfiles traffic, Organizations organizations,
            ApplicationEventPublisher events, Clock clock, LegsFirst legsFirst) {
        this.dispatch = dispatch;
        this.orders = orders;
        this.orderPlanning = orderPlanning;
        this.orderExecution = orderExecution;
        this.customers = customers;
        this.plans = plans;
        this.travel = travel;
        this.traffic = traffic;
        this.organizations = organizations;
        this.events = events;
        this.clock = clock;
        this.legsFirst = legsFirst;
    }

    /**
     * Where a pending order could go on the day's routes that are not finished, best first. Each route appears once,
     * with its best position.
     */
    @Transactional(readOnly = true)
    public DispatchViews.InsertionOptions options(UUID orderId) {
        NewStop added = newStop(orderId);
        List<Route> routes = dispatch.routesOn(added.order().serviceDate()).stream()
                .filter(route -> route.status() != RouteStatus.COMPLETED)
                .toList();
        List<Candidate> candidates = evaluate(added, routes);
        List<DispatchViews.InsertionOption> options = new ArrayList<>();
        for (Candidate candidate : candidates) {
            options.add(option(candidate, added, options.isEmpty()));
        }
        return new DispatchViews.InsertionOptions(orderId, added.order().externalRef(),
                added.location().customerName(), added.dimensions(), options);
    }

    /**
     * Puts a pending order on a route at its best place, as {@link #options} offered it. Stops after it on a route not
     * started yet get new planned times; on a route on the street tracking re-estimates them.
     */
    public DispatchViews.StopView add(UUID orderId, UUID routeId) {
        return legsFirst.run(() -> placesOf(orderId, routeId), () -> addLocked(orderId, routeId));
    }

    // The places whose legs adding the stop will use, read before locking the route
    private List<GeoPoint> placesOf(UUID orderId, UUID routeId) {
        NewStop added = newStop(orderId);
        Route route = dispatch.findRoute(routeId).orElseThrow(RouteNotFoundException::new);
        List<GeoPoint> points = new ArrayList<>();
        points.add(added.location().point());
        draft(route, dispatch.stopsOf(route.id()), plans.limits(route.scenarioId()).orElse(null), points,
                clock.instant(), added);
        return points;
    }

    private DispatchViews.StopView addLocked(UUID orderId, UUID routeId) {
        NewStop added = newStop(orderId);
        Route route = dispatch.findRouteForUpdate(routeId).orElseThrow(RouteNotFoundException::new);
        if (!route.serviceDate().equals(added.order().serviceDate())) {
            throw new InvalidDispatchException("The order is for " + added.order().serviceDate()
                    + "; pick a route of that day");
        }
        if (route.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "That route is already finished");
        }
        Candidate candidate = evaluate(added, List.of(route)).getFirst();
        Placement best = candidate.placement();
        ZoneId zone = added.zone();
        Stop stop = new Stop(Ids.newId(), route.id(), best.sequence(), added.location().locationId(),
                added.location().customerName(), added.location().point(), added.snapshot(),
                added.location().serviceSeconds(), added.amountDueCents(),
                at(route.serviceDate(), zone, best.arrivesAt()), at(route.serviceDate(), zone, best.departsAt()),
                StopStatus.PENDING, null, null, null, null, null, 0,
                List.of(new StopOrder(orderId, added.order().externalRef(), null, null)));
        dispatch.insertStop(stop);
        if (route.status() == RouteStatus.ASSIGNED) {
            for (Timing timing : best.timings()) {
                if (timing.stopId() != null) {
                    dispatch.replanStop(timing.stopId(), at(route.serviceDate(), zone, timing.arrivesAt()),
                            at(route.serviceDate(), zone, timing.departsAt()));
                }
            }
        }
        dispatch.touchRoute(route.id());
        orderPlanning.markPlanned(route.serviceDate(), List.of(orderId));
        if (route.status() == RouteStatus.STARTED) {
            orderExecution.markInTransit(List.of(orderId));
        }
        events.publishEvent(new DispatchEvent.StopAdded(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), stop.id(), stop.customerName()));
        return DispatchViews.StopView.of(dispatch.findStop(stop.id()).orElseThrow(), null);
    }

    private record NewStop(PlannableOrder order, LocationDetails location, List<TimeWindow> windows, long[] delivery,
            long[] pickup, long amountDueCents, StopSnapshot snapshot, List<String> dimensions, ZoneId zone) {
    }

    private record Candidate(Route route, Placement placement, PlanLimits limits, ShiftLimits shift,
            Set<VehicleSkill> missingSkills) {
    }

    private NewStop newStop(UUID orderId) {
        PlannableOrder order = orders.pending(orderId).orElseThrow(() -> new DispatchStateException("ORDER_NOT_PENDING",
                "Only a pending order (on no route yet) can be added to a route"));
        LocationDetails location = customers.locations(List.of(order.locationId())).get(order.locationId());
        if (location == null) {
            throw new DispatchStateException("LOCATION_NOT_FOUND", "The order's location no longer exists");
        }
        if (location.point() == null || !location.confirmed()) {
            throw new DispatchStateException("LOCATION_NOT_CONFIRMED",
                    "Confirm the location of %s on the map first".formatted(location.customerName()));
        }
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        int dimensions = settings.dimensionCount();
        List<TimeWindow> windows = order.window() != null
                ? List.of(order.window())
                : location.windowsOn(order.serviceDate().getDayOfWeek());
        long[] delivery = sized(order.demand(), dimensions);
        long[] pickup = sized(order.pickup(), dimensions);
        long amountDue = order.amountDueCents() == null ? 0 : order.amountDueCents();
        List<String> notes = order.notes() == null || order.notes().isBlank()
                ? List.of()
                : List.of(order.externalRef() + ": " + order.notes().strip());
        StopSnapshot snapshot = new StopSnapshot(location.customerCode(), location.address(), location.phone(),
                location.accessNotes(), windows, Arrays.stream(delivery).boxed().toList(),
                Arrays.stream(pickup).boxed().toList(), notes);
        return new NewStop(order, location, windows, delivery, pickup, amountDue, snapshot,
                settings.capacityDimensions(), settings.timeZone());
    }

    /**
     * The best placement on each route, best route first: one travel matrix for the new place and every route.
     */
    private List<Candidate> evaluate(NewStop added, List<Route> routes) {
        if (routes.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Stop>> stops = dispatch.stopsOf(routes.stream().map(Route::id).toList());
        Map<UUID, Optional<PlanLimits>> limits = new HashMap<>();
        List<GeoPoint> points = new ArrayList<>();
        points.add(added.location().point());
        Instant now = clock.instant();
        List<RouteDraft> drafts = new ArrayList<>();
        for (Route route : routes) {
            PlanLimits planLimits = limits.computeIfAbsent(route.scenarioId(), plans::limits).orElse(null);
            drafts.add(draft(route, stops.getOrDefault(route.id(), List.of()), planLimits, points, now, added));
        }
        TravelMatrix matrix = travel.matrix(points);
        Insertion.Travel legs = Insertion.Travel.of(matrix,
                TrafficHours.of(traffic, added.order().serviceDate()));
        Visit newVisit = new Visit(null, 0, 0, windows(added.windows()),
                added.location().serviceSeconds(), added.delivery(), added.pickup());
        List<Candidate> candidates = new ArrayList<>();
        for (RouteDraft draft : drafts) {
            Placement best = Insertion.placements(draft.state(), newVisit, legs).getFirst();
            Set<VehicleSkill> missing = EnumSet.noneOf(VehicleSkill.class);
            missing.addAll(added.location().requiredSkills());
            missing.addAll(added.order().requiredSkills());
            if (draft.shift() != null) {
                missing.removeIf(skill -> draft.shift().skills().contains(skill.name()));
            } else {
                missing.clear();
            }
            candidates.add(new Candidate(draft.route(), best, draft.limits(), draft.shift(), missing));
        }
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.placement().problems() + c.missingSkills().size())
                .thenComparingLong(c -> c.placement().addedSeconds())
                .thenComparingLong(c -> c.placement().addedMeters()));
        return candidates;
    }

    private record RouteDraft(Route route, RouteState state, PlanLimits limits, ShiftLimits shift) {
    }

    // Adds the route's places to the matrix's points and replays where it stands
    private RouteDraft draft(Route route, List<Stop> stops, PlanLimits limits, List<GeoPoint> points, Instant now,
            NewStop added) {
        RouteStates.Built built = RouteStates.build(route, stops, limits, points, now, added.zone(),
                added.delivery().length);
        return new RouteDraft(route, built.state(), limits, built.shift());
    }

    private DispatchViews.InsertionOption option(Candidate candidate, NewStop added, boolean recommended) {
        Route route = candidate.route();
        Placement placement = candidate.placement();
        ZoneId zone = added.zone();
        List<Stop> stops = dispatch.stopsOf(route.id());
        String after = stops.stream()
                .filter(stop -> stop.status() != StopStatus.CANCELLED && stop.sequence() < placement.sequence())
                .reduce((first, second) -> second)
                .map(Stop::customerName)
                .orElse(null);
        List<Long> capacity = candidate.shift() == null ? null : candidate.shift().capacity();
        return new DispatchViews.InsertionOption(route.id(), route.vehicleName(), route.driverName(),
                route.status().name(), placement.index() + 1, after,
                at(route.serviceDate(), zone, placement.arrivesAt()), placement.addedSeconds(),
                placement.addedMeters(), placement.newLate(), placement.madeLate(),
                Arrays.stream(placement.peakLoad()).boxed().toList(), capacity, placement.overCapacity(),
                placement.overShiftSeconds(), placement.overWorkdaySeconds(),
                candidate.missingSkills().stream().map(Enum::name).sorted().toList(),
                placement.problems() == 0 && candidate.missingSkills().isEmpty(), recommended);
    }

    private static long[][] windows(List<TimeWindow> windows) {
        return RouteStates.windows(windows);
    }

    private static long[] sized(List<Long> quantities, int dimensions) {
        return RouteStates.sized(quantities, dimensions);
    }

    private static Instant at(LocalDate day, ZoneId zone, long secondsOfDay) {
        return RouteStates.at(day, zone, secondsOfDay);
    }
}
