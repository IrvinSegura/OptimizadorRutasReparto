package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.domain.model.OrderOutcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository.DriverFile;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What other modules read about routes: the route a driver is on, a stop's receipt and orders, the visits to a
 * location and how a route went.
 */
@Service
class DispatchQueryService implements DispatchQueries {

    private final DispatchRepository dispatch;
    private final ProofRepository proofRepository;
    private final DriverFileRepository files;
    private final FileLinks links;

    DispatchQueryService(DispatchRepository dispatch, ProofRepository proofRepository, DriverFileRepository files,
            FileLinks links) {
        this.dispatch = dispatch;
        this.proofRepository = proofRepository;
        this.files = files;
        this.links = links;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TrackedRoute> startedRouteOf(UUID driverId, LocalDate date) {
        return dispatch.routesOfDriver(driverId, date).stream()
                .filter(route -> route.status() == RouteStatus.STARTED)
                .findFirst()
                .map(this::tracked);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TrackedRoute> route(UUID routeId) {
        return dispatch.findRoute(routeId).map(this::tracked);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TrackedRoute> routeOfStop(UUID stopId) {
        return dispatch.findStop(stopId).flatMap(stop -> dispatch.findRoute(stop.routeId())).map(this::tracked);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TrackedStop> cancelledStop(UUID stopId) {
        return dispatch.findStop(stopId).filter(stop -> stop.status() == StopStatus.CANCELLED)
                .map(DispatchQueryService::trackedStop);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DeliveryReceipt> receiptOf(UUID stopId) {
        Optional<Stop> found = dispatch.findStop(stopId);
        Optional<Proof> proof = found.flatMap(stop -> proofRepository.findProof(stop.id()));
        if (proof.isEmpty()) {
            return Optional.empty();
        }
        Stop stop = found.get();
        Proof given = proof.get();
        String currency = dispatch.findRoute(stop.routeId()).map(Route::currency).orElse(null);
        List<UUID> ids = Stream.concat(given.photoFileIds().stream(),
                Stream.ofNullable(given.signatureFileId())).toList();
        Map<UUID, DriverFile> stored = files.files(ids);
        URI signature = given.signatureFileId() == null ? null : links.link(stored.get(given.signatureFileId()));
        List<URI> photos = given.photoFileIds().stream().map(stored::get).map(links::link)
                .filter(Objects::nonNull).toList();
        List<ReceiptOrder> lines = stop.orders().stream()
                .map(order -> new ReceiptOrder(order.orderRef(),
                        order.outcome() == null ? null : order.outcome().name(), order.reason()))
                .toList();
        return Optional.of(new DeliveryReceipt(given.receivedBy(), given.recordedAt(), stop.amountDueCents(),
                given.amountCollectedCents(), given.paymentMethod() == null ? null : given.paymentMethod().name(),
                currency, given.returnedContainers(), stop.snapshot().delivery(), lines, signature, photos));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StopOrderOutcome> ordersOf(UUID stopId) {
        return dispatch.findStop(stopId)
                .map(stop -> stop.orders().stream()
                        .map(order -> new StopOrderOutcome(order.orderId(), order.orderRef(),
                                order.outcome() == null ? null : order.outcome().name(), order.reason()))
                        .toList())
                .orElse(List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocationVisit> visitsTo(UUID locationId, LocalDate from, LocalDate to, int limit) {
        List<Stop> stops = dispatch.stopsAtLocation(locationId, from, to, limit);
        Map<UUID, Optional<LocalDate>> dates = new HashMap<>();
        stops.forEach(stop -> dates.computeIfAbsent(stop.routeId(),
                id -> dispatch.findRoute(id).map(Route::serviceDate)));
        return stops.stream()
                .filter(stop -> dates.get(stop.routeId()).isPresent())
                .map(stop -> new LocationVisit(stop.id(), stop.routeId(), dates.get(stop.routeId()).get(), stop.status().name(),
                        stop.plannedArrival(), stop.completedAt(),
                        stop.orders().stream().map(StopOrder::orderRef).filter(Objects::nonNull).toList()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> routeIdsBetween(LocalDate from, LocalDate to) {
        return dispatch.routeIdsBetween(from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RouteOutcome> outcome(UUID routeId) {
        return dispatch.findRoute(routeId).map(route -> {
            List<Stop> stops = dispatch.stopsOf(route.id()).stream()
                    .filter(stop -> stop.status() != StopStatus.CANCELLED)
                    .toList();
            Map<UUID, Proof> proofs = proofRepository.proofsOf(stops.stream().map(Stop::id).toList());
            List<StopOutcome> outcomes = stops.stream().map(stop -> {
                Proof proof = proofs.get(stop.id());
                boolean shortDelivered = stop.status() == StopStatus.PARTIALLY_DELIVERED
                        || stop.orders().stream().anyMatch(order -> order.outcome() != null
                                && order.outcome() != OrderOutcome.DELIVERED);
                return new StopOutcome(stop.id(), stop.sequence(), stop.locationId(), stop.snapshot().customerCode(),
                        stop.customerName(), stop.point(), stop.status().name(), stop.snapshot().windows(),
                        stop.plannedArrival(), stop.serviceSeconds(), stop.arrivedAt(), stop.completedAt(),
                        stop.failureReason() == null ? null : stop.failureReason().name(), shortDelivered,
                        stop.snapshot().delivery(), proof == null ? null : proof.outsideGeofence(),
                        proof == null ? null : proof.point());
            }).toList();
            return new RouteOutcome(route.id(), route.scenarioId(), route.serviceDate(), route.vehicleId(),
                    route.vehicleName(), route.driverId(), route.driverName(), route.status().name(),
                    route.plannedStart(), route.plannedEnd(), route.startedAt(), route.completedAt(),
                    route.plannedDistanceMeters(), route.odometerStartKm(), route.odometerEndKm(), outcomes);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<TrackedRoute> routesOn(LocalDate date) {
        List<Route> routes = dispatch.routesOn(date);
        Map<UUID, List<Stop>> stops = dispatch.stopsOf(routes.stream().map(Route::id).toList());
        return routes.stream().map(route -> tracked(route, stops.getOrDefault(route.id(), List.of()))).toList();
    }

    private TrackedRoute tracked(Route route) {
        return tracked(route, dispatch.stopsOf(route.id()));
    }

    private static TrackedRoute tracked(Route route, Collection<Stop> stops) {
        List<TrackedStop> tracked = new ArrayList<>();
        for (Stop stop : stops) {
            if (stop.status() != StopStatus.CANCELLED) {
                tracked.add(trackedStop(stop));
            }
        }
        return new TrackedRoute(route.id(), route.serviceDate(), route.vehicleId(), route.vehicleName(),
                route.driverId(), route.driverName(), route.status().name(), route.depot(), route.endDepot(),
                route.plannedStart(), route.plannedEnd(), route.startedAt(), tracked);
    }

    private static TrackedStop trackedStop(Stop stop) {
        return new TrackedStop(stop.id(), stop.sequence(), stop.customerName(), stop.point(),
                stop.status().name(), stop.status().isOpen(), stop.plannedArrival(), stop.serviceSeconds(),
                stop.snapshot().windows(), stop.arrivedAt(), stop.completedAt(), stop.locationId(),
                stop.snapshot().address(), stop.snapshot().phone(),
                stop.orders().stream().map(StopOrder::orderRef).filter(Objects::nonNull).toList(),
                stop.failureReason() == null ? null : stop.failureReason().name());
    }
}
