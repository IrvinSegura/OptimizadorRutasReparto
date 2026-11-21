package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.BreakView;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverDay;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverRoute;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverSettings;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.StopView;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the driver app downloads: today's route, whole so the phone can work without signal, and the last days.
 */
@Service
public class DriverDayService {

    /** How many past routes the driver app lists at most. */
    public static final int MAX_HISTORY = 60;

    private final DispatchRepository dispatch;
    private final ProofRepository proofRepository;
    private final IncidentRepository incidentRepository;
    private final Organizations organizations;
    private final Clock clock;

    DriverDayService(DispatchRepository dispatch, ProofRepository proofRepository,
            IncidentRepository incidentRepository, Organizations organizations, Clock clock) {
        this.dispatch = dispatch;
        this.proofRepository = proofRepository;
        this.incidentRepository = incidentRepository;
        this.organizations = organizations;
        this.clock = clock;
    }

    /**
     * The driver's route for today in the organization's time zone, whole, so the phone can work without signal.
     */
    @Transactional(readOnly = true)
    public DriverDay today(UUID driverId) {
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        LocalDate today = LocalDate.now(clock.withZone(settings.timeZone()));
        DriverSettings driverSettings = new DriverSettings(settings.timeZone().getId(), settings.currency(),
                settings.capacityDimensions(), settings.capacityUnits(), settings.requirePhoto(),
                settings.requireSignature(), settings.cashOnDelivery(), settings.geofenceRadiusMeters(),
                organizations.contactPhoneOf(TenantContext.requireOrganizationId()).orElse(null));
        // A route started yesterday that runs past midnight is still the day's work until the driver completes it
        Optional<Route> lateRoute = dispatch.routesOfDriverBefore(driverId, today, 1).stream()
                .filter(started -> started.status() == RouteStatus.STARTED)
                .findFirst();
        // A started route first, then one still to start, then the last finished one
        Optional<Route> route = lateRoute.isPresent() ? lateRoute : dispatch.routesOfDriver(driverId, today).stream()
                .min(Comparator.comparing((Route r) -> switch (r.status()) {
                    case STARTED -> 0;
                    case ASSIGNED -> 1;
                    case COMPLETED -> 2;
                }));
        return new DriverDay(today, driverSettings, route.map(this::driverRoute).orElse(null));
    }

    /**
     * The driver's last days before today, latest first: how each route went, to check a delivery or a cash count.
     */
    @Transactional(readOnly = true)
    public List<RouteSummary> history(UUID driverId, int days) {
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());
        LocalDate today = LocalDate.now(clock.withZone(settings.timeZone()));
        List<Route> routes = dispatch.routesOfDriverBefore(driverId, today, Math.clamp(days, 1, MAX_HISTORY));
        List<UUID> ids = routes.stream().map(Route::id).toList();
        Map<UUID, List<Stop>> stops = dispatch.stopsOf(ids);
        Map<UUID, Proof> proofs = proofRepository.proofsOf(stops.values().stream().flatMap(List::stream)
                .map(Stop::id).toList());
        List<Incident> incidents = incidentRepository.incidentsOf(ids);
        Map<UUID, List<RouteBreak>> breaks = dispatch.breaksOf(ids);
        return routes.stream()
                .map(route -> RouteSummaries.of(route, stops.getOrDefault(route.id(), List.of()), proofs, incidents,
                        breaks.getOrDefault(route.id(), List.of()), null, clock.instant()))
                .toList();
    }

    private DriverRoute driverRoute(Route route) {
        List<Stop> stops = dispatch.stopsOf(route.id()).stream()
                .filter(stop -> stop.status() != StopStatus.CANCELLED)
                .toList();
        Map<UUID, Proof> proofs = proofRepository.proofsOf(stops.stream().map(Stop::id).toList());
        List<BreakView> breaks = dispatch.breaksOf(List.of(route.id())).getOrDefault(route.id(), List.of()).stream()
                .map(BreakView::of).toList();
        return new DriverRoute(route.id(), route.status().name(), route.vehicleName(), route.plate(),
                route.depotName(), route.depot(), route.returnDepotName(), route.returnDepot(), route.plannedStart(),
                route.plannedEnd(), route.startedAt(),
                route.completedAt(), route.odometerStartKm(), route.cashCountedCents(), route.version(),
                stops.stream().map(stop -> StopView.of(stop, proofs.get(stop.id()))).toList(), breaks);
    }
}
