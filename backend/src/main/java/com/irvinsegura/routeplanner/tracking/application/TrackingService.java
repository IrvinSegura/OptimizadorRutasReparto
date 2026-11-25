package com.irvinsegura.routeplanner.tracking.application;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.geo.RouteGeometryProvider;
import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.UnavailableException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.EtaShifted;
import com.irvinsegura.routeplanner.tracking.RouteActivity;
import com.irvinsegura.routeplanner.tracking.TrackingAlert.StopRunningLate;
import com.irvinsegura.routeplanner.tracking.TrackingAlert.VehicleOffRoute;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.ArrivalSuggestion;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.IngestResult;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.LiveUpdate;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.RouteTracking;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.StopEtaView;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.VehiclePosition;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Filtered;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.OpenStop;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Ping;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.RouteNotStartedException;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.StopEta;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.TrackedRouteNotFoundException;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository.LastPosition;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository.StoredEta;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GPS in, positions and arrival estimates out. The organization must be bound. Transactions are short and the routing
 * engine is asked outside them, so a slow engine never holds a database connection.
 */
@Service
public class TrackingService {

    public static final int MAX_BATCH = 500;

    private static final Logger log = LoggerFactory.getLogger(TrackingService.class);

    // Estimates follow the vehicle at most this often; dispatch changes refresh them at once
    private static final Duration ETA_REFRESH = Duration.ofMinutes(2);
    // How far back the arrival check looks for the vehicle standing still
    private static final Duration DWELL_LOOKBACK = Duration.ofMinutes(5);
    // Phones start the GPS a little before they record the start of the route
    private static final Duration BEFORE_START = Duration.ofMinutes(10);
    // Phone clocks drift; points from further ahead are wrong
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(2);
    // A truck silent for longer may be anywhere along its route: estimates from there still move forward with the
    // clock, but are too unsure to call a stop late
    private static final Duration STALE_POSITION = Duration.ofMinutes(10);
    // Farther than this from the planned path counts as a detour; straight-line paths (no routing engine) cut corners
    private static final int OFF_ROUTE_METERS = 800;

    private final TrackingRepository tracking;
    private final DispatchQueries dispatch;
    private final Organizations organizations;
    private final TravelMatrixProvider travel;
    private final RouteGeometryProvider geometry;
    private final TrafficProfiles traffic;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final TransactionTemplate reads;
    private final Clock clock;
    // The planned line only changes when the stops do; the key carries them in order
    private final Cache<List<Object>, List<GeoPoint>> plannedLines = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterAccess(Duration.ofHours(12))
            .build();
    // Jumps waiting for confirmation, per route. Losing one (a restart, another instance) only delays the jump
    private final Cache<UUID, List<Ping>> pendingJumps = Caffeine.newBuilder()
            .maximumSize(5_000)
            .expireAfterWrite(Duration.ofMinutes(15))
            .build();
    // Alerts already announced: a late stop once, a detour once per leg. Losing these only announces one again
    private final Cache<UUID, Boolean> announcedLate = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(Duration.ofDays(1))
            .build();
    private final Cache<UUID, Boolean> announcedShifts = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(Duration.ofDays(1))
            .build();
    private final Cache<List<UUID>, Boolean> announcedDetours = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofDays(1))
            .build();

    TrackingService(TrackingRepository tracking, DispatchQueries dispatch, Organizations organizations,
            TravelMatrixProvider travel, RouteGeometryProvider geometry, TrafficProfiles traffic,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager, Clock clock) {
        this.tracking = tracking;
        this.dispatch = dispatch;
        this.organizations = organizations;
        this.travel = travel;
        this.geometry = geometry;
        this.traffic = traffic;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * Keeps the trustworthy points of a batch the driver's phone sent for its route. Sending a batch again keeps
     * nothing new.
     *
     * @throws TrackedRouteNotFoundException if the route is not the driver's
     * @throws RouteNotStartedException if the driver has not started it
     */
    public IngestResult ingest(UUID driverId, UUID routeId, List<Ping> batch) {
        UUID organizationId = TenantContext.requireOrganizationId();
        Instant now = clock.instant();
        Ingested ingested = transactions.execute(status -> {
            TrackedRoute route = dispatch.route(routeId)
                    .filter(found -> driverId.equals(found.driverId()))
                    .orElseThrow(() -> new TrackedRouteNotFoundException(routeId));
            if (route.startedAt() == null) {
                throw new RouteNotStartedException(routeId);
            }
            Instant earliest = route.startedAt().minus(BEFORE_START);
            Instant latest = now.plus(CLOCK_SKEW);
            List<Ping> inRange = batch.stream()
                    .filter(ping -> !ping.recordedAt().isBefore(earliest) && !ping.recordedAt().isAfter(latest))
                    .toList();
            Ping previous = tracking.lastPosition(routeId).map(LastPosition::ping).orElse(null);
            Filtered filtered = TrackingModel.filter(previous, pendingJumps.asMap().getOrDefault(routeId, List.of()),
                    inRange);
            List<Ping> kept = filtered.kept();
            tracking.record(routeId, route.serviceDate(), kept, now);
            if (filtered.pending().isEmpty()) {
                pendingJumps.invalidate(routeId);
            } else {
                pendingJumps.put(routeId, filtered.pending());
            }
            if (kept.isEmpty()) {
                return new Ingested(route, kept, null);
            }
            Ping newest = kept.getLast();
            OperatingSettings settings = organizations.operatingSettings(organizationId);
            List<Ping> recent = tracking.pingsSince(routeId, newest.recordedAt().minus(DWELL_LOOKBACK));
            return new Ingested(route, kept, suggestion(route, newest, recent, settings.geofenceRadiusMeters()));
        });
        if (ingested.kept().isEmpty()) {
            return new IngestResult(0, null);
        }
        Ping newest = ingested.kept().getLast();
        events.publishEvent(LiveUpdate.position(organizationId, position(ingested.route(), newest)));
        events.publishEvent(new RouteActivity(organizationId, routeId));
        if ("STARTED".equals(ingested.route().status())) {
            checkDetour(ingested.route(), ingested.kept());
            refresh(ingested.route(), new LastPosition(routeId, ingested.route().serviceDate(), newest), false);
        }
        return new IngestResult(ingested.kept().size(), ingested.suggestion());
    }

    /**
     * Estimates the arrival at every stop the route still has to visit, from the vehicle's last position, now.
     */
    public void refreshEtas(UUID routeId) {
        Optional<Snapshot> snapshot = reads.execute(status -> dispatch.route(routeId)
                .map(route -> new Snapshot(route, tracking.lastPosition(routeId).orElse(null))));
        snapshot.ifPresent(found -> refresh(found.route(), found.position(), true));
    }

    /**
     * Estimates again every started route of the bound organization's day whose estimates are older than the
     * refresh interval, so an arrival time never stays in the past while a phone is silent.
     *
     * @return how many routes were estimated again
     */
    public int refreshDueEtas() {
        UUID organizationId = TenantContext.requireOrganizationId();
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, reads.execute(status ->
                organizations.operatingSettings(organizationId)).timeZone());
        // Yesterday's routes too: one that runs past midnight keeps its estimates until it is completed
        List<Snapshot> due = reads.execute(status -> Stream.concat(dispatch.routesOn(today.minusDays(1)).stream(),
                        dispatch.routesOn(today).stream())
                .filter(route -> "STARTED".equals(route.status()))
                .filter(route -> !recentlyEstimated(tracking.etas(route.id()), now, null))
                .map(route -> new Snapshot(route, tracking.lastPosition(route.id()).orElse(null)))
                .toList());
        due.forEach(snapshot -> refresh(snapshot.route(), snapshot.position(), true));
        return due.size();
    }

    /**
     * The arrival estimates of the driver's route, estimated again first if they are older than the refresh interval.
     *
     * @throws TrackedRouteNotFoundException if the route is not the driver's
     */
    public List<StopEtaView> driverEtas(UUID driverId, UUID routeId) {
        TrackedRoute route = reads.execute(status -> dispatch.route(routeId)
                .filter(found -> driverId.equals(found.driverId()))
                .orElseThrow(() -> new TrackedRouteNotFoundException(routeId)));
        if ("STARTED".equals(route.status())
                && !recentlyEstimated(reads.execute(status -> tracking.etas(routeId)), clock.instant(), null)) {
            refreshEtas(routeId);
        }
        return route(routeId).stops();
    }

    /**
     * Every route of the day with where its vehicle was last seen.
     */
    public List<VehiclePosition> positions(LocalDate date) {
        return reads.execute(status -> {
            Map<UUID, LastPosition> positions = tracking.lastPositionsOn(date).stream()
                    .collect(Collectors.toMap(LastPosition::routeId, Function.identity()));
            return dispatch.routesOn(date).stream()
                    .map(route -> position(route, Optional.ofNullable(positions.get(route.id()))
                            .map(LastPosition::ping)
                            .orElse(null)))
                    .toList();
        });
    }

    /**
     * A route as the dispatcher follows it: where the vehicle is, when it reaches each stop, and the path it took
     * against the planned one.
     */
    public RouteTracking route(UUID routeId) {
        UUID organizationId = TenantContext.requireOrganizationId();
        Detail detail = reads.execute(status -> {
            TrackedRoute route = dispatch.route(routeId).orElseThrow(() -> new TrackedRouteNotFoundException(routeId));
            return new Detail(route, tracking.lastPosition(routeId).map(LastPosition::ping).orElse(null),
                    tracking.etas(routeId), tracking.trace(routeId),
                    organizations.operatingSettings(organizationId));
        });
        TrackedRoute route = detail.route();
        Map<UUID, StoredEta> etas = detail.etas().stream()
                .collect(Collectors.toMap(StoredEta::stopId, Function.identity()));
        List<StopEtaView> stops = route.stops().stream().map(stop -> {
            StoredEta stored = etas.get(stop.id());
            Instant eta = !stop.open() ? null : stored != null ? stored.eta() : stop.plannedArrival();
            boolean late = eta != null && stop.arrivedAt() == null
                    && TrackingModel.late(eta, stop.windows(), route.serviceDate(), detail.settings().timeZone());
            return new StopEtaView(stop.id(), stop.sequence(), stop.customerName(), stop.status(),
                    stop.plannedArrival(), eta, late, stored != null ? stored.source() : "PLAN");
        }).toList();
        return new RouteTracking(route.id(), position(route, detail.position()), stops, plannedLine(route),
                detail.trace());
    }

    private void refresh(TrackedRoute route, LastPosition position, boolean force) {
        UUID organizationId = TenantContext.requireOrganizationId();
        Instant now = clock.instant();
        if (!"STARTED".equals(route.status())) {
            if ("COMPLETED".equals(route.status())) {
                transactions.executeWithoutResult(status -> tracking.replaceEtas(route.id(), List.of(), now, "GPS"));
                events.publishEvent(LiveUpdate.eta(organizationId, route.serviceDate(), route.id()));
                events.publishEvent(new RouteActivity(organizationId, route.id()));
            }
            return;
        }
        if (!force && recentlyEstimated(reads.execute(status -> tracking.etas(route.id())), now, "GPS")) {
            return;
        }
        OperatingSettings settings = reads.execute(status -> organizations.operatingSettings(organizationId));
        TrafficProfile profile = traffic.active();
        double[] hourly = profile.neutral() ? null : profile.hourly(route.serviceDate().getDayOfWeek());
        List<TrackedStop> open = visitingOrder(route.stops());
        GeoPoint origin = position != null ? position.ping().point() : route.depot();
        List<GeoPoint> points = new ArrayList<>();
        points.add(origin);
        open.forEach(stop -> points.add(stop.point()));
        long[] legs = legs(points);
        List<OpenStop> stops = open.stream()
                .map(stop -> new OpenStop(stop.id(), stop.point(), stop.serviceSeconds(), stop.windows(),
                        stop.arrivedAt()))
                .toList();
        List<StopEta> etas = TrackingModel.estimate(now, stops, legs, route.serviceDate(), settings.timeZone(),
                hourly);
        String source = position != null ? "GPS" : "PLAN";
        // Only a recent position says where the truck is: from an old one, or from the depot, a delay is a guess
        boolean trusted = position != null && position.ping().recordedAt().isAfter(now.minus(STALE_POSITION));
        List<StopEta> newlyLate = !trusted ? List.<StopEta>of() : etas.stream()
                .filter(StopEta::late)
                .filter(eta -> announcedLate.getIfPresent(eta.stopId()) == null)
                .toList();
        // A stop the driver is already at was estimated with its arrival: that is no promise
        List<StopEta> promised = new ArrayList<>();
        for (int i = 0; i < etas.size(); i++) {
            if (stops.get(i).arrivedAt() == null) {
                promised.add(etas.get(i));
            }
        }
        List<EtaShifted> shifts = !trusted ? List.of() : shifts(route, promised);
        transactions.executeWithoutResult(status -> {
            tracking.replaceEtas(route.id(), etas, now, source);
            tracking.recordFirstEtas(route.id(), promised, now, source);
            // In the same transaction, so the alert is stored with the estimate that caused it
            newlyLate.forEach(eta -> events.publishEvent(new StopRunningLate(organizationId, route.serviceDate(),
                    route.id(), eta.stopId(), eta.eta())));
            shifts.forEach(events::publishEvent);
        });
        newlyLate.forEach(eta -> announcedLate.put(eta.stopId(), true));
        shifts.forEach(shift -> announcedShifts.put(shift.stopId(), true));
        events.publishEvent(LiveUpdate.eta(organizationId, route.serviceDate(), route.id()));
        events.publishEvent(new RouteActivity(organizationId, route.id()));
    }

    // The stops whose estimate moved far from the first one, each announced once
    private List<EtaShifted> shifts(TrackedRoute route, List<StopEta> promised) {
        List<StopEta> candidates = promised.stream()
                .filter(eta -> announcedShifts.getIfPresent(eta.stopId()) == null)
                .toList();
        if (candidates.isEmpty()) {
            return List.of();
        }
        Map<UUID, Instant> first = new HashMap<>();
        reads.execute(status -> tracking.firstEtas(candidates.stream().map(StopEta::stopId).toList()))
                .forEach(stored -> first.put(stored.stopId(), stored.eta()));
        UUID organizationId = TenantContext.requireOrganizationId();
        return candidates.stream()
                .filter(eta -> first.containsKey(eta.stopId())
                        && TrackingModel.shifted(first.get(eta.stopId()), eta.eta()))
                .map(eta -> new EtaShifted(organizationId, route.serviceDate(), route.id(), eta.stopId(),
                        first.get(eta.stopId()), eta.eta()))
                .toList();
    }

    // A detour is announced once per leg: the stop the truck was heading to names the leg
    private void checkDetour(TrackedRoute route, List<Ping> kept) {
        if (kept.size() < TrackingModel.OFF_PATH_CONFIRMATIONS) {
            return;
        }
        UUID nextStop = visitingOrder(route.stops()).stream().findFirst().map(TrackedStop::id).orElse(null);
        List<UUID> leg = Arrays.asList(route.id(), nextStop);
        if (announcedDetours.getIfPresent(leg) != null) {
            return;
        }
        List<GeoPoint> path = plannedLine(route);
        if (!TrackingModel.offPath(kept, path, OFF_ROUTE_METERS)) {
            return;
        }
        int distance = (int) Math.round(TrackingModel.distanceToPathMeters(kept.getLast().point(), path));
        UUID organizationId = TenantContext.requireOrganizationId();
        transactions.executeWithoutResult(status -> events.publishEvent(new VehicleOffRoute(organizationId,
                route.serviceDate(), route.id(), nextStop, distance)));
        announcedDetours.put(leg, true);
    }

    // Whether the newest estimate (of that source, any if null) is younger than the refresh interval
    private static boolean recentlyEstimated(List<StoredEta> stored, Instant now, String source) {
        return stored.stream()
                .filter(eta -> source == null || source.equals(eta.source()))
                .map(StoredEta::computedAt)
                .max(Comparator.naturalOrder())
                .filter(computed -> computed.isAfter(now.minus(ETA_REFRESH)))
                .isPresent();
    }

    // Where the driver is first, then the pending stops in order; skipped ones were left for later
    private static List<TrackedStop> visitingOrder(List<TrackedStop> stops) {
        List<TrackedStop> ordered = new ArrayList<>();
        stops.stream().filter(stop -> "ARRIVED".equals(stop.status())).forEach(ordered::add);
        stops.stream().filter(stop -> "PENDING".equals(stop.status())).forEach(ordered::add);
        stops.stream().filter(stop -> "SKIPPED".equals(stop.status())).forEach(ordered::add);
        return ordered;
    }

    // Driving time of each consecutive leg; a rough guess if the routing engine is down
    private long[] legs(List<GeoPoint> points) {
        long[] legs = new long[points.size() - 1];
        if (legs.length == 0) {
            return legs;
        }
        try {
            // The truck's position is never cached; only the legs between stops are
            long[] driven = travel.legSecondsFrom(points);
            System.arraycopy(driven, 0, legs, 0, legs.length);
        } catch (UnavailableException e) {
            log.warn("Routing engine unavailable, estimating arrivals from straight lines: {}", e.getMessage());
            for (int i = 0; i < legs.length; i++) {
                legs[i] = TrackingModel.roughDrivingSeconds(points.get(i), points.get(i + 1));
            }
        }
        return legs;
    }

    // The pending stop the vehicle has been standing at, the nearest if several are that close
    private static ArrivalSuggestion suggestion(TrackedRoute route, Ping newest, List<Ping> recent, int radiusMeters) {
        if (!"STARTED".equals(route.status())
                || route.stops().stream().anyMatch(stop -> "ARRIVED".equals(stop.status()))) {
            return null;
        }
        return route.stops().stream()
                .filter(stop -> "PENDING".equals(stop.status()))
                .filter(stop -> TrackingModel.dwellsAt(stop.point(), radiusMeters, recent))
                .min(Comparator.comparingDouble(stop -> stop.point().distanceMetersTo(newest.point())))
                .map(stop -> new ArrivalSuggestion(stop.id(), stop.customerName(),
                        (int) Math.round(stop.point().distanceMetersTo(newest.point()))))
                .orElse(null);
    }

    private List<GeoPoint> plannedLine(TrackedRoute route) {
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(route.depot());
        route.stops().forEach(stop -> waypoints.add(stop.point()));
        waypoints.add(route.endDepot());
        List<Object> key = new ArrayList<>();
        key.add(route.id());
        route.stops().forEach(stop -> key.add(stop.id()));
        try {
            return plannedLines.get(key, ignored -> geometry.geometry(waypoints));
        } catch (UnavailableException e) {
            return waypoints;
        }
    }

    private static VehiclePosition position(TrackedRoute route, Ping ping) {
        if (ping == null) {
            return new VehiclePosition(route.id(), route.serviceDate(), route.vehicleId(), route.vehicleName(),
                    route.driverName(), route.status(), null, null, null, null, null, null, null);
        }
        return new VehiclePosition(route.id(), route.serviceDate(), route.vehicleId(), route.vehicleName(),
                route.driverName(), route.status(), ping.recordedAt(), ping.point().latitude(),
                ping.point().longitude(), ping.accuracyMeters(), ping.speedMps(), ping.heading(),
                ping.batteryPercent());
    }

    private record Ingested(TrackedRoute route, List<Ping> kept, ArrivalSuggestion suggestion) {
    }

    private record Snapshot(TrackedRoute route, LastPosition position) {
    }

    private record Detail(TrackedRoute route, Ping position, List<StoredEta> etas, List<GeoPoint> trace,
            OperatingSettings settings) {
    }
}
