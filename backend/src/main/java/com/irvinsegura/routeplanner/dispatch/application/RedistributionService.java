package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Timing;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution.Blocker;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution.Target;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing.Outcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.orders.OrderExecution;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PlanLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * When a vehicle cannot go on (a breakdown, an accident), its stops nobody has reached yet go to the other routes of
 * the day where they fit without breaking a rule. The dispatcher sees which route takes which stop and what it costs
 * each one, and applies it; the stops already visited and the one the driver is at stay. Getting the goods from the
 * broken vehicle to the others is up to the office.
 */
@Service
public class RedistributionService {

    private final DispatchRepository dispatch;
    private final CustomerQueries customers;
    private final PublishedPlans plans;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final Organizations organizations;
    private final OrderExecution orderExecution;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final LegsFirst legsFirst;

    RedistributionService(DispatchRepository dispatch, CustomerQueries customers, PublishedPlans plans,
            TravelMatrixProvider travel, TrafficProfiles traffic, Organizations organizations,
            OrderExecution orderExecution,
            ApplicationEventPublisher events, Clock clock, LegsFirst legsFirst) {
        this.dispatch = dispatch;
        this.customers = customers;
        this.plans = plans;
        this.travel = travel;
        this.traffic = traffic;
        this.organizations = organizations;
        this.orderExecution = orderExecution;
        this.events = events;
        this.clock = clock;
        this.legsFirst = legsFirst;
    }

    /**
     * Which route of the day would take each stop of this one that nobody has reached yet.
     */
    @Transactional(readOnly = true)
    public Proposal propose(UUID routeId) {
        Route route = dispatch.findRoute(routeId).orElseThrow(RouteNotFoundException::new);
        if (route.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "That route is already finished");
        }
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        ZoneId zone = settings.timeZone();
        int dimensions = settings.dimensionCount();
        List<Stop> moving = movable(dispatch.stopsOf(route.id()));
        List<Route> others = dispatch.routesOn(route.serviceDate()).stream()
                .filter(other -> !other.id().equals(route.id()) && other.status() != RouteStatus.COMPLETED)
                .toList();

        List<GeoPoint> points = new ArrayList<>();
        Map<UUID, Optional<PlanLimits>> limits = new HashMap<>();
        Map<UUID, List<Stop>> stopsOf = others.isEmpty() ? Map.of()
                : dispatch.stopsOf(others.stream().map(Route::id).toList());
        Instant now = clock.instant();
        List<RouteStates.Built> built = new ArrayList<>();
        for (Route other : others) {
            PlanLimits planLimits = limits.computeIfAbsent(other.scenarioId(), plans::limits).orElse(null);
            built.add(RouteStates.build(other, stopsOf.getOrDefault(other.id(), List.of()), planLimits, points, now,
                    zone, dimensions));
        }
        List<Visit> visits = new ArrayList<>();
        Map<UUID, Stop> byId = new HashMap<>();
        for (Stop stop : moving) {
            int point = points.size();
            points.add(stop.point());
            visits.add(RouteStates.visit(stop, point, dimensions));
            byId.put(stop.id(), stop);
        }
        Map<UUID, LocationDetails> locations = moving.isEmpty() ? Map.of()
                : customers.locations(moving.stream().map(Stop::locationId).distinct().toList());
        List<Target> targets = new ArrayList<>();
        for (RouteStates.Built target : built) {
            Map<UUID, Boolean> allowed = new HashMap<>();
            for (Stop stop : moving) {
                LocationDetails location = locations.get(stop.locationId());
                Set<VehicleSkill> required = location == null ? Set.of() : location.requiredSkills();
                allowed.put(stop.id(), target.shift() == null
                        || required.stream().allMatch(skill -> target.shift().skills().contains(skill.name())));
            }
            targets.add(new Target(onBoard(target.state()), allowed));
        }

        Insertion.Travel legs = Insertion.Travel.of(moving.isEmpty() ? null : travel.matrix(points),
                TrafficHours.of(traffic, route.serviceDate()));
        Redistribution.Result result = Redistribution.distribute(targets, visits, legs);

        LocalDate day = route.serviceDate();
        List<Receiver> receivers = new ArrayList<>();
        for (int t = 0; t < built.size(); t++) {
            RouteStates.Built target = built.get(t);
            List<Visit> order = result.orders().get(t);
            List<ReceivedStop> received = new ArrayList<>();
            Outcome before = Resequencing.evaluate(target.state(), target.state().ahead(), legs, Map.of());
            Outcome after = Resequencing.evaluate(target.state(), order, legs, Map.of());
            for (int i = 0; i < order.size(); i++) {
                Stop stop = byId.get(order.get(i).stopId());
                if (stop != null) {
                    received.add(new ReceivedStop(stop.id(), stop.customerName(), i + 1,
                            RouteStates.at(day, zone, after.timings().get(i).arrivesAt())));
                }
            }
            if (received.isEmpty()) {
                continue;
            }
            Route other = target.route();
            receivers.add(new Receiver(other.id(), other.vehicleName(), other.driverName(), other.status().name(),
                    received, RouteStates.at(day, zone, before.returnsAt()), RouteStates.at(day, zone, after.returnsAt()),
                    after.meters() - before.meters(), order.stream().map(Visit::stopId).toList()));
        }
        receivers.sort((a, b) -> Integer.compare(b.received().size(), a.received().size()));
        List<LeftStop> left = new ArrayList<>();
        result.left().forEach((stopId, blocker) -> left.add(
                new LeftStop(stopId, byId.get(stopId).customerName(), blocker.name())));
        return new Proposal(route.id(), route.vehicleName(), route.driverName(), route.status().name(),
                moving.size(), receivers, left);
    }

    /**
     * Moves the stops as a proposal gave them: each receiving route with its stops ahead in the new order. Refused
     * with {@code ROUTE_CHANGED} if any of those routes, or the stops to move, changed since.
     */
    public Proposal apply(UUID routeId, List<ReceiverOrder> receivers) {
        Set<UUID> targets = receivers == null ? Set.of()
                : receivers.stream().map(ReceiverOrder::routeId).collect(java.util.stream.Collectors.toSet());
        return legsFirst.run(() -> placesOf(routeId, targets), () -> applyLocked(routeId, receivers));
    }

    // The places whose legs moving the stops will use, read before locking the routes
    private List<GeoPoint> placesOf(UUID routeId, Set<UUID> targetIds) {
        Route source = dispatch.findRoute(routeId).orElseThrow(RouteNotFoundException::new);
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        List<GeoPoint> points = new ArrayList<>();
        Instant now = clock.instant();
        for (UUID id : targetIds) {
            dispatch.findRoute(id).ifPresent(target -> RouteStates.build(target, dispatch.stopsOf(id),
                    plans.limits(target.scenarioId()).orElse(null), points, now, settings.timeZone(),
                    settings.dimensionCount()));
        }
        movable(dispatch.stopsOf(source.id())).forEach(stop -> points.add(stop.point()));
        return points;
    }

    private Proposal applyLocked(UUID routeId, List<ReceiverOrder> receivers) {
        if (receivers == null || receivers.isEmpty()) {
            throw new InvalidDispatchException("Say which route takes which stops");
        }
        Set<UUID> targetIds = new HashSet<>();
        for (ReceiverOrder receiver : receivers) {
            if (receiver.routeId().equals(routeId) || !targetIds.add(receiver.routeId())) {
                throw new InvalidDispatchException("Give each receiving route once, and not the route itself");
            }
        }
        // Always lock routes in the same order, so two moves between them cannot deadlock
        Map<UUID, Route> locked = new HashMap<>();
        for (UUID id : Stream.concat(Stream.of(routeId), targetIds.stream()).sorted().toList()) {
            locked.put(id, dispatch.findRouteForUpdate(id).orElseThrow(RouteNotFoundException::new));
        }
        Route source = locked.get(routeId);
        if (source.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "That route is already finished");
        }
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        ZoneId zone = settings.timeZone();
        int dimensions = settings.dimensionCount();
        Map<UUID, Stop> movable = new HashMap<>();
        movable(dispatch.stopsOf(source.id())).forEach(stop -> movable.put(stop.id(), stop));
        Set<UUID> taken = new HashSet<>();
        Instant now = clock.instant();

        record Plan(Route route, List<Stop> ahead, List<UUID> order, List<Stop> incoming) {
        }
        List<Plan> work = new ArrayList<>();
        for (ReceiverOrder receiver : receivers) {
            Route target = locked.get(receiver.routeId());
            if (!target.serviceDate().equals(source.serviceDate())) {
                throw new InvalidDispatchException("Stops can only move to routes of the same day");
            }
            if (target.status() == RouteStatus.COMPLETED) {
                throw changed();
            }
            List<UUID> order = receiver.order();
            if (order == null || order.isEmpty() || new HashSet<>(order).size() != order.size()) {
                throw new InvalidDispatchException("Give every stop ahead on each receiving route once");
            }
            PlanLimits limits = plans.limits(target.scenarioId()).orElse(null);
            List<Stop> ahead = RouteStates.build(target, dispatch.stopsOf(target.id()), limits, new ArrayList<>(), now,
                    zone, dimensions).ahead();
            Set<UUID> aheadIds = new HashSet<>(ahead.stream().map(Stop::id).toList());
            List<Stop> incoming = new ArrayList<>();
            for (UUID id : order) {
                if (aheadIds.contains(id)) {
                    continue;
                }
                Stop stop = movable.get(id);
                if (stop == null || !taken.add(id)) {
                    throw changed();
                }
                incoming.add(stop);
            }
            if (order.size() != ahead.size() + incoming.size() || incoming.isEmpty()) {
                throw changed();
            }
            work.add(new Plan(target, ahead, order, incoming));
        }

        for (Plan plan : work) {
            Route target = plan.route();
            int next = dispatch.lastSequenceOf(target.id());
            List<Integer> slots = new ArrayList<>(plan.ahead().stream().map(Stop::sequence).sorted().toList());
            for (Stop stop : plan.incoming()) {
                Stop current = dispatch.findStopForUpdate(stop.id()).orElseThrow(StopNotFoundException::new);
                Stop moved = current.movedTo(target.id(), ++next);
                if (!dispatch.updateStop(moved)) {
                    throw changed();
                }
                slots.add(next);
            }
            Map<UUID, Integer> sequences = new HashMap<>();
            for (int i = 0; i < plan.order().size(); i++) {
                sequences.put(plan.order().get(i), slots.get(i));
            }
            dispatch.resequenceStops(target.id(), sequences);
            if (target.status() == RouteStatus.ASSIGNED) {
                orderExecution.markBackInDepot(plan.incoming().stream().flatMap(stop -> stop.orderIds().stream())
                        .toList());
                replan(target, zone, dimensions, now);
            } else {
                orderExecution.markInTransit(plan.incoming().stream().flatMap(stop -> stop.orderIds().stream()).toList());
            }
            dispatch.touchRoute(target.id());
            for (Stop stop : plan.incoming()) {
                events.publishEvent(new DispatchEvent.StopReassigned(TenantContext.requireOrganizationId(), target.id(),
                        target.serviceDate(), stop.id(), source.id()));
            }
        }
        dispatch.touchRoute(source.id());
        return propose(source.id());
    }

    // A route not started yet gets new planned times for its stops, the way the optimizer would time them
    private void replan(Route route, ZoneId zone, int dimensions, Instant now) {
        PlanLimits limits = plans.limits(route.scenarioId()).orElse(null);
        List<GeoPoint> points = new ArrayList<>();
        RouteStates.Built built = RouteStates.build(route, dispatch.stopsOf(route.id()), limits, points, now, zone,
                dimensions);
        Insertion.Travel legs = Insertion.Travel.of(travel.matrix(points),
                TrafficHours.of(traffic, route.serviceDate()));
        Outcome outcome = Resequencing.evaluate(built.state(), built.state().ahead(), legs, Map.of());
        for (Timing timing : outcome.timings()) {
            dispatch.replanStop(timing.stopId(), RouteStates.at(route.serviceDate(), zone, timing.arrivesAt()),
                    RouteStates.at(route.serviceDate(), zone, timing.departsAt()));
        }
    }

    // The goods change trucks during the day, so what bounds a receiving truck is what it still carries: the stops
    // ahead, not those already delivered. Returns already collected are not counted
    private static Insertion.RouteState onBoard(Insertion.RouteState state) {
        return new Insertion.RouteState(state.depotPoint(), state.startPoint(), state.startsAt(), state.leftAt(),
                state.ahead(), state.ahead(), state.lastSequence(), state.capacity(), state.endsAt(),
                state.maxWorkSeconds(), state.toleranceSeconds());
    }

    // Stops nobody has reached yet: the only ones that can change vehicle
    private static List<Stop> movable(List<Stop> stops) {
        return stops.stream()
                .filter(stop -> stop.status() == StopStatus.PENDING || stop.status() == StopStatus.SKIPPED)
                .toList();
    }

    private static DispatchStateException changed() {
        return new DispatchStateException("ROUTE_CHANGED",
                "The routes or their stops changed meanwhile; ask for a new proposal");
    }

    /**
     * @param position where it goes among the receiving route's stops ahead, from 1
     */
    public record ReceivedStop(UUID stopId, String customerName, int position, Instant arrival) {
    }

    /**
     * A route that takes stops, and what it costs it.
     *
     * @param order every stop ahead on the route with the received ones, in the proposed order: what to apply
     */
    public record Receiver(UUID routeId, String vehicleName, String driverName, String routeStatus,
            List<ReceivedStop> received, Instant returnsBefore, Instant returnsAfter, long addedMeters,
            List<UUID> order) {

        public Receiver {
            received = List.copyOf(received);
            order = List.copyOf(order);
        }
    }

    /**
     * A stop that fits on no route without breaking a rule.
     *
     * @param reason a {@link Blocker}: NO_ROUTES, SKILLS, LATE, MAKES_OTHERS_LATE, CAPACITY, SHIFT, WORKDAY
     */
    public record LeftStop(UUID stopId, String customerName, String reason) {
    }

    /**
     * @param pending stops of the route nobody has reached yet: the ones that can move
     * @param receivers the routes that take stops, the one taking most first
     * @param left the stops that fit nowhere and stay on the route
     */
    public record Proposal(UUID routeId, String vehicleName, String driverName, String routeStatus, int pending,
            List<Receiver> receivers, List<LeftStop> left) {

        public Proposal {
            receivers = List.copyOf(receivers);
            left = List.copyOf(left);
        }
    }

    public record ReceiverOrder(UUID routeId, List<UUID> order) {
    }
}
