package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.OrderStop;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteDetail;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.StopView;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository.ChangeReceipt;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The routes of the day as dispatchers follow them: the list, one route in detail, where an order goes and the routes
 * of past days nobody finished.
 */
@Service
public class RouteQueryService {

    /** How far back the office is reminded of routes nobody finished. */
    static final int UNFINISHED_LOOKBACK_DAYS = 31;

    private final DispatchRepository dispatch;
    private final ProofRepository proofRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentReviewService incidents;
    private final Clock clock;

    RouteQueryService(DispatchRepository dispatch, ProofRepository proofRepository,
            IncidentRepository incidentRepository, IncidentReviewService incidents, Clock clock) {
        this.dispatch = dispatch;
        this.proofRepository = proofRepository;
        this.incidentRepository = incidentRepository;
        this.incidents = incidents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RouteSummary> routes(LocalDate date) {
        List<Route> routes = dispatch.routesOn(date);
        List<UUID> ids = routes.stream().map(Route::id).toList();
        Map<UUID, List<Stop>> stops = dispatch.stopsOf(ids);
        Map<UUID, Proof> proofs = proofRepository.proofsOf(stops.values().stream().flatMap(List::stream)
                .map(Stop::id).toList());
        List<Incident> incidents = incidentRepository.incidentsOf(ids);
        Map<UUID, List<RouteBreak>> breaks = dispatch.breaksOf(ids);
        Map<UUID, ChangeReceipt> receipts = dispatch.changeReceiptsOf(ids);
        return routes.stream()
                .map(route -> RouteSummaries.of(route, stops.getOrDefault(route.id(), List.of()), proofs, incidents,
                        breaks.getOrDefault(route.id(), List.of()), receipts.get(route.id()), clock.instant()))
                .toList();
    }

    @Transactional(readOnly = true)
    public RouteDetail detail(UUID id) {
        Route route = dispatch.findRoute(id).orElseThrow(RouteNotFoundException::new);
        List<Stop> stops = dispatch.stopsOf(id);
        Map<UUID, Proof> proofs = proofRepository.proofsOf(stops.stream().map(Stop::id).toList());
        List<Incident> found = incidentRepository.incidentsOf(List.of(id));
        List<RouteBreak> breaks = dispatch.breaksOf(List.of(id)).getOrDefault(id, List.of());
        ChangeReceipt receipt = dispatch.changeReceiptsOf(List.of(id)).get(id);
        return new RouteDetail(RouteSummaries.of(route, stops, proofs, found, breaks, receipt, clock.instant()),
                route.depot(), route.returnDepot(),
                stops.stream().map(stop -> StopView.of(stop, proofs.get(stop.id()))).toList(),
                incidents.views(found));
    }

    /**
     * Where an order goes: its stop and the route around it, or nothing while no plan has placed it.
     */
    @Transactional(readOnly = true)
    public Optional<OrderStop> stopOfOrder(UUID orderId) {
        return dispatch.stopOfOrder(orderId).map(stop -> new OrderStop(stop.id(), detail(stop.routeId())));
    }

    /**
     * Routes of past days nobody finished, up to a month back: they still show as on the street until the office
     * or the driver closes them.
     */
    @Transactional(readOnly = true)
    public List<RouteSummary> unfinishedBefore(LocalDate date) {
        List<LocalDate> days = dispatch.unfinishedRoutesBetween(date.minusDays(UNFINISHED_LOOKBACK_DAYS),
                date.minusDays(1)).stream().map(Route::serviceDate).distinct().toList();
        return days.stream()
                .flatMap(day -> routes(day).stream())
                .filter(summary -> !"COMPLETED".equals(summary.status()))
                .toList();
    }
}
