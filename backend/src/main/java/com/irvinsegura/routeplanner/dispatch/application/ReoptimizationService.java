package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Timing;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing.Outcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing.Proposal;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.fleet.FleetQueries.ZoneRestriction;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PlanLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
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
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the stops still ahead on a published route in a better order, from where the vehicle is now and at the
 * current time: useful when the day went off plan (traffic, a long stop, a stop added later). The dispatcher sees the
 * proposal as a difference against the current order and applies it; the driver hears about the new order at once.
 * Only the order changes: the vehicle, its load and the stops already visited stay.
 */
@Service
public class ReoptimizationService {

    private final DispatchRepository dispatch;
    private final PublishedPlans plans;
    private final FleetQueries fleet;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final LegsFirst legsFirst;

    ReoptimizationService(DispatchRepository dispatch, PublishedPlans plans, FleetQueries fleet,
            TravelMatrixProvider travel, TrafficProfiles traffic, Organizations organizations,
            ApplicationEventPublisher events, Clock clock, LegsFirst legsFirst) {
        this.dispatch = dispatch;
        this.plans = plans;
        this.fleet = fleet;
        this.travel = travel;
        this.traffic = traffic;
        this.organizations = organizations;
        this.events = events;
        this.clock = clock;
        this.legsFirst = legsFirst;
    }

    /**
     * The better order for one route, or the current one when nothing beats it.
     */
    @Transactional(readOnly = true)
    public RouteProposal propose(UUID routeId) {
        Route route = dispatch.findRoute(routeId).orElseThrow(RouteNotFoundException::new);
        return proposal(route);
    }

    /**
     * Every route of the day not finished yet whose order can improve, the biggest gain first.
     */
    @Transactional(readOnly = true)
    public List<RouteProposal> proposeDay(LocalDate date) {
        List<RouteProposal> proposals = new ArrayList<>();
        for (Route route : dispatch.routesOn(date)) {
            if (route.status() == RouteStatus.COMPLETED) {
                continue;
            }
            RouteProposal proposal = proposal(route);
            if (proposal.improves()) {
                proposals.add(proposal);
            }
        }
        proposals.sort((a, b) -> {
            int byProblems = Integer.compare(b.current().problems() - b.proposed().problems(),
                    a.current().problems() - a.proposed().problems());
            return byProblems != 0 ? byProblems
                    : Long.compare(b.current().returnsAt().getEpochSecond() - b.proposed().returnsAt().getEpochSecond(),
                            a.current().returnsAt().getEpochSecond() - a.proposed().returnsAt().getEpochSecond());
        });
        return proposals;
    }

    /**
     * Puts the stops ahead in the given order, the one a proposal offered. Refused if the stops ahead changed since
     * (the driver closed one, the office added or moved one): the dispatcher asks for a new proposal.
     *
     * @param order every stop still ahead, each once
     */
    public RouteProposal apply(UUID routeId, List<UUID> order) {
        return legsFirst.run(() -> placesOf(routeId), () -> applyLocked(routeId, order));
    }

    // The places whose legs applying will use, read before locking the route
    private List<GeoPoint> placesOf(UUID routeId) {
        Route route = dispatch.findRoute(routeId).orElseThrow(RouteNotFoundException::new);
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        List<GeoPoint> points = new ArrayList<>();
        RouteStates.build(route, dispatch.stopsOf(route.id()), plans.limits(route.scenarioId()).orElse(null), points,
                clock.instant(), settings.timeZone(), settings.dimensionCount());
        return points;
    }

    private RouteProposal applyLocked(UUID routeId, List<UUID> order) {
        Route route = dispatch.findRouteForUpdate(routeId).orElseThrow(RouteNotFoundException::new);
        if (route.status() == RouteStatus.COMPLETED) {
            throw new DispatchStateException("ROUTE_COMPLETED", "That route is already finished");
        }
        if (order == null || order.isEmpty() || new HashSet<>(order).size() != order.size()) {
            throw new InvalidDispatchException("Give every stop still ahead once, in the new order");
        }
        Context context = context(route);
        List<Stop> ahead = context.built().ahead();
        if (ahead.size() != order.size()
                || !ahead.stream().map(Stop::id).collect(java.util.stream.Collectors.toSet()).containsAll(order)) {
            throw new DispatchStateException("ROUTE_CHANGED",
                    "The stops still ahead changed meanwhile; ask for a new proposal");
        }
        // The stops ahead keep the places they had between them, now in the new order
        List<Integer> slots = ahead.stream().map(Stop::sequence).sorted().toList();
        Map<UUID, Integer> sequences = new HashMap<>();
        int moved = 0;
        for (int i = 0; i < order.size(); i++) {
            sequences.put(order.get(i), slots.get(i));
            if (!ahead.get(i).id().equals(order.get(i))) {
                moved++;
            }
        }
        if (moved == 0) {
            return proposal(route);
        }
        dispatch.resequenceStops(route.id(), sequences);
        if (route.status() == RouteStatus.ASSIGNED) {
            Map<UUID, Visit> byId = new HashMap<>();
            context.built().state().ahead().forEach(visit -> byId.put(visit.stopId(), visit));
            List<Visit> visits = order.stream().map(byId::get).toList();
            Outcome outcome = Resequencing.evaluate(context.built().state(), visits, context.travel(), context.closed());
            for (Timing timing : outcome.timings()) {
                dispatch.replanStop(timing.stopId(), RouteStates.at(route.serviceDate(), context.zone(), timing.arrivesAt()),
                        RouteStates.at(route.serviceDate(), context.zone(), timing.departsAt()));
            }
        }
        dispatch.touchRoute(route.id());
        events.publishEvent(new DispatchEvent.StopsResequenced(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), moved));
        return proposal(dispatch.findRoute(route.id()).orElseThrow());
    }

    private record Context(RouteStates.Built built, Insertion.Travel travel, Map<UUID, long[][]> closed,
            ZoneId zone) {
    }

    private Context context(Route route) {
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        PlanLimits limits = plans.limits(route.scenarioId()).orElse(null);
        List<GeoPoint> points = new ArrayList<>();
        RouteStates.Built built = RouteStates.build(route, dispatch.stopsOf(route.id()), limits, points,
                clock.instant(), settings.timeZone(), settings.dimensionCount());
        TravelMatrix matrix = built.ahead().isEmpty() ? null : travel.matrix(points);
        Insertion.Travel legs = Insertion.Travel.of(matrix, TrafficHours.of(traffic, route.serviceDate()));
        return new Context(built, legs, closedHours(built), settings.timeZone());
    }

    // When each stop ahead is closed to this vehicle; a plan made before vehicle types were kept has no zones
    private Map<UUID, long[][]> closedHours(RouteStates.Built built) {
        String type = built.shift() == null ? null : built.shift().vehicleType();
        if (type == null || built.ahead().isEmpty()) {
            return Map.of();
        }
        Map<GeoPoint, List<ZoneRestriction>> zones = fleet.restrictionsAt(
                built.ahead().stream().map(Stop::point).distinct().toList());
        Map<UUID, long[][]> closed = new HashMap<>();
        for (Stop stop : built.ahead()) {
            List<long[]> spans = new ArrayList<>();
            for (ZoneRestriction zone : zones.getOrDefault(stop.point(), List.of())) {
                if (!zone.blockedVehicleTypes().contains(type)) {
                    continue;
                }
                if (zone.from() == null || zone.to() == null) {
                    spans.add(new long[] {0, 86_400});
                } else if (zone.from().isBefore(zone.to())) {
                    spans.add(new long[] {zone.from().toSecondOfDay(), zone.to().toSecondOfDay()});
                } else {
                    spans.add(new long[] {zone.from().toSecondOfDay(), 86_400});
                    spans.add(new long[] {0, zone.to().toSecondOfDay()});
                }
            }
            if (!spans.isEmpty()) {
                closed.put(stop.id(), spans.toArray(long[][]::new));
            }
        }
        return closed;
    }

    private RouteProposal proposal(Route route) {
        Context context = context(route);
        Proposal proposal = Resequencing.propose(context.built().state(), context.travel(), context.closed());
        Map<UUID, Stop> stops = new HashMap<>();
        context.built().ahead().forEach(stop -> stops.put(stop.id(), stop));
        Map<UUID, Integer> currentPlace = new HashMap<>();
        Map<UUID, Timing> currentTiming = new HashMap<>();
        for (int i = 0; i < proposal.current().order().size(); i++) {
            UUID id = proposal.current().order().get(i).stopId();
            currentPlace.put(id, i + 1);
            currentTiming.put(id, proposal.current().timings().get(i));
        }
        Outcome current = proposal.current();
        Outcome proposed = proposal.proposed();
        LocalDate day = route.serviceDate();
        ZoneId zone = context.zone();
        List<StopChange> changes = new ArrayList<>();
        for (int i = 0; i < proposed.order().size(); i++) {
            Visit visit = proposed.order().get(i);
            Stop stop = stops.get(visit.stopId());
            Timing before = currentTiming.get(visit.stopId());
            Timing after = proposed.timings().get(i);
            changes.add(new StopChange(stop.id(), stop.customerName(), currentPlace.get(stop.id()), i + 1,
                    RouteStates.at(day, zone, before.arrivesAt()), RouteStates.at(day, zone, after.arrivesAt()),
                    late(visit, before.arrivesAt(), context), late(visit, after.arrivesAt(), context),
                    closed(context, stop.id(), after.arrivesAt())));
        }
        int visited = Math.toIntExact(dispatch.stopsOf(route.id()).stream()
                .filter(stop -> !stop.status().isOpen()).count());
        return new RouteProposal(route.id(), route.vehicleName(), route.driverName(), route.status().name(),
                visited, summary(current, day, zone), summary(proposed, day, zone),
                proposal.worthApplying(), changes);
    }

    private static boolean late(Visit visit, long arrival, Context context) {
        long[][] windows = visit.windows();
        return windows.length > 0
                && arrival > windows[windows.length - 1][1] + context.built().state().toleranceSeconds();
    }

    private static boolean closed(Context context, UUID stopId, long arrival) {
        long[][] spans = context.closed().get(stopId);
        if (spans == null) {
            return false;
        }
        long t = Math.floorMod(arrival, 86_400L);
        for (long[] span : spans) {
            if (t >= span[0] && t < span[1]) {
                return true;
            }
        }
        return false;
    }

    private static OrderSummary summary(Outcome outcome, LocalDate day, ZoneId zone) {
        return new OrderSummary(outcome.problems(), outcome.lateStops(), outcome.zoneStops(),
                Math.round(outcome.lateSeconds() / 60.0), RouteStates.at(day, zone, outcome.returnsAt()),
                outcome.meters(), outcome.overShift(), outcome.overWorkday());
    }

    /**
     * How the stops ahead play out in one order.
     *
     * @param problems rules broken: stops late, stops in a closed zone, back after the shift, workday too long
     * @param meters from where the vehicle is now, through every stop ahead, back to the depot
     */
    public record OrderSummary(int problems, int lateStops, int zoneStops, long lateMinutes, Instant returnsAt,
            long meters, boolean overShift, boolean overWorkday) {
    }

    /**
     * @param currentPosition where it is now among the stops ahead, from 1
     * @param proposedPosition where the proposal puts it
     */
    public record StopChange(UUID stopId, String customerName, int currentPosition, int proposedPosition,
            Instant currentArrival, Instant proposedArrival, boolean lateNow, boolean lateProposed,
            boolean zoneClosedProposed) {
    }

    /**
     * @param visited stops already closed on the route, which stay as they are
     * @param improves whether applying it is worth it: a different order that breaks fewer rules, or is at least a
     *        minute less late, or back at least a minute sooner, or at least 100 m shorter (see
     *        {@link Resequencing.Proposal#worthApplying()})
     *        back sooner or drives less
     * @param stops the stops ahead in the proposed order
     */
    public record RouteProposal(UUID routeId, String vehicleName, String driverName, String routeStatus, int visited,
            OrderSummary current, OrderSummary proposed, boolean improves, List<StopChange> stops) {

        public RouteProposal {
            stops = List.copyOf(stops);
        }
    }
}
