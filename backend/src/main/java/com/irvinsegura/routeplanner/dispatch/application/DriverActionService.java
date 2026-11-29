package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.CheckItem;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.FailureReason;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentKind;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.InvalidDispatchException;
import com.irvinsegura.routeplanner.dispatch.domain.model.OrderOutcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.PaymentMethod;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.VehicleCheck;
import com.irvinsegura.routeplanner.dispatch.domain.port.ProofRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverActionLog.LoggedAction;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverActionLog.Outcome;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverActionLog.Result;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverActionLog;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository;
import com.irvinsegura.routeplanner.orders.OrderExecution;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.InvalidCoordinatesException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Applies what a driver's phone queued while it had no signal. Each action is applied at most once, keyed by the id
 * the phone gave it, in its own transaction: one action that cannot be applied is answered as rejected and the rest of
 * the batch goes on. Actions run in the order the phone recorded them.
 */
@Service
public class DriverActionService {

    public static final int MAX_BATCH = 100;

    private static final Logger log = LoggerFactory.getLogger(DriverActionService.class);
    // A phone's clock may be off, and a queue may wait a day for signal; beyond that its time is not trusted
    private static final Duration OLDEST_DEVICE_TIME = Duration.ofDays(3);

    public enum Kind {
        START_ROUTE,
        ARRIVE,
        DELIVER,
        FAIL,
        SKIP,
        REPORT_INCIDENT,
        CLOSE_CASH,
        COMPLETE_ROUTE,
        /** A pause: lunch, refueling, rest. The office sees the driver is not late, just stopped. */
        START_BREAK,
        END_BREAK,
        /** The driver read the office's changes to the route; the monitor stops showing them as unseen. */
        SEE_CHANGES,
        /** The driver checked the truck before leaving; what was not right becomes an alert. */
        CHECK_VEHICLE
    }

    /**
     * Who sends the batch, from the access token.
     */
    public record DriverContext(UUID driverId, UUID deviceId) {
    }

    public record OrderResult(UUID orderId, String outcome, String reason) {
    }

    /**
     * One action as the phone recorded it. Which fields matter depends on the kind; the rest are null.
     *
     * @param deviceTime when it happened on the phone
     */
    public record DriverAction(
            UUID clientActionId,
            String kind,
            Instant deviceTime,
            UUID routeId,
            UUID stopId,
            Double latitude,
            Double longitude,
            Integer odometerKm,
            String receivedBy,
            List<OrderResult> orders,
            List<UUID> photoIds,
            UUID signatureId,
            Long amountCollectedCents,
            String paymentMethod,
            Integer returnedContainers,
            String reason,
            String notes,
            UUID incidentId,
            String incidentKind,
            String description,
            Long cashCountedCents,
            List<String> failedChecks) {

        public DriverAction {
            orders = orders == null ? List.of() : List.copyOf(orders);
            photoIds = photoIds == null ? List.of() : List.copyOf(photoIds);
            failedChecks = failedChecks == null ? List.of() : List.copyOf(failedChecks);
        }

        Set<UUID> files() {
            Set<UUID> files = new HashSet<>(photoIds);
            if (signatureId != null) {
                files.add(signatureId);
            }
            return files;
        }
    }

    /**
     * @param result APPLIED, DUPLICATE (sent before; {@code original} says how it went), REJECTED (will never apply:
     *        the code says why) or RETRY (not recorded: send it again later, e.g. once its photos are uploaded)
     */
    public record ActionResult(UUID clientActionId, String result, String original, String code, String message) {
    }

    private final DispatchRepository dispatch;
    private final ProofRepository proofRepository;
    private final IncidentRepository incidentRepository;
    private final DriverActionLog actions;
    private final DriverFileRepository files;
    private final OrderExecution orders;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate transactions;

    DriverActionService(DispatchRepository dispatch, ProofRepository proofRepository,
            IncidentRepository incidentRepository, DriverActionLog actions, DriverFileRepository files,
            OrderExecution orders, Organizations organizations, ApplicationEventPublisher events, JsonMapper json,
            Clock clock, PlatformTransactionManager transactionManager) {
        this.dispatch = dispatch;
        this.proofRepository = proofRepository;
        this.incidentRepository = incidentRepository;
        this.actions = actions;
        this.files = files;
        this.orders = orders;
        this.organizations = organizations;
        this.events = events;
        this.json = json;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Applies a batch in the order the phone recorded it and says what happened to each action, in the order sent.
     */
    public List<ActionResult> apply(DriverContext driver, List<DriverAction> batch) {
        if (batch.size() > MAX_BATCH) {
            throw new InvalidDispatchException("Send at most %d actions at a time".formatted(MAX_BATCH));
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        OperatingSettings settings = transactions.execute(status -> organizations.operatingSettings(organizationId));
        Map<UUID, Outcome> known = transactions.execute(status -> actions.find(
                batch.stream().map(DriverAction::clientActionId).toList()));
        ActionResult[] results = new ActionResult[batch.size()];
        Set<UUID> seen = new HashSet<>();
        // One "now" for the whole batch: reading the clock inside the comparator gave actions without a device time
        // a different time on each comparison, so a START_BREAK could sort before the START_ROUTE sent ahead of it
        Instant now = clock.instant();
        List<Instant> times = batch.stream().map(action -> effectiveTime(action.deviceTime(), now)).toList();
        List<Integer> order = IntStream.range(0, batch.size()).boxed()
                .sorted(Comparator.comparing(times::get).thenComparing(Comparator.naturalOrder()))
                .toList();
        for (int index : order) {
            DriverAction action = batch.get(index);
            if (!seen.add(action.clientActionId())) {
                results[index] = new ActionResult(action.clientActionId(), "DUPLICATE", null, null,
                        "Sent twice in the same batch");
                continue;
            }
            Outcome before = known.get(action.clientActionId());
            results[index] = before != null
                    ? duplicate(action, before)
                    : applyOne(driver, action, settings);
        }
        return List.of(results);
    }

    // An odometer reading a truck can have; the phone sends whole kilometers with at most 7 digits
    private static final int MAX_ODOMETER_KM = 9_999_999;

    // Numbers no form produces: a phone with a bug or a hand-made request must not save a negative payment
    private static void checkRanges(DriverAction action) {
        if (action.odometerKm() != null && (action.odometerKm() < 0 || action.odometerKm() > MAX_ODOMETER_KM)) {
            throw new InvalidDispatchException("The odometer must be between 0 and %d km".formatted(MAX_ODOMETER_KM));
        }
        if (action.amountCollectedCents() != null && action.amountCollectedCents() < 0
                || action.cashCountedCents() != null && action.cashCountedCents() < 0
                || action.returnedContainers() != null && action.returnedContainers() < 0) {
            throw new InvalidDispatchException("Amounts and containers cannot be negative");
        }
    }

    private ActionResult applyOne(DriverContext driver, DriverAction action, OperatingSettings settings) {
        Set<UUID> referenced = action.files();
        if (!referenced.isEmpty()) {
            Set<UUID> uploaded = transactions.execute(status -> files.uploadedBy(driver.driverId(), referenced));
            if (!uploaded.containsAll(referenced)) {
                return new ActionResult(action.clientActionId(), "RETRY", null, "FILE_NOT_UPLOADED",
                        "Upload its photos and signature first");
            }
        }
        Instant receivedAt = clock.instant();
        Instant at = effectiveTime(action.deviceTime());
        try {
            Boolean applied = transactions.execute(status -> {
                if (!actions.insertIfAbsent(logged(driver, action, at, receivedAt, Result.APPLIED, null))) {
                    return false;
                }
                apply(driver, action, at, settings);
                return true;
            });
            return Boolean.TRUE.equals(applied)
                    ? new ActionResult(action.clientActionId(), "APPLIED", null, null, null)
                    : duplicate(action, transactions.execute(status -> actions.find(action.clientActionId()))
                            .orElseThrow());
        } catch (DomainException e) {
            Boolean recorded = transactions.execute(status -> actions.insertIfAbsent(
                    logged(driver, action, at, receivedAt, Result.REJECTED, e.getCode())));
            if (!Boolean.TRUE.equals(recorded)) {
                return duplicate(action, transactions.execute(status -> actions.find(action.clientActionId()))
                        .orElseThrow());
            }
            return new ActionResult(action.clientActionId(), "REJECTED", null, e.getCode(), e.getMessage());
        } catch (RuntimeException e) {
            // Nothing was recorded: the phone keeps the action and sends it again
            log.error("Driver action {} ({}) could not be applied", action.clientActionId(), action.kind(), e);
            return new ActionResult(action.clientActionId(), "RETRY", null, "SERVER_ERROR",
                    "The server could not apply it now; it will be sent again");
        }
    }

    private static ActionResult duplicate(DriverAction action, Outcome before) {
        return new ActionResult(action.clientActionId(), "DUPLICATE", before.result().name(), before.reason(), null);
    }

    private LoggedAction logged(DriverContext driver, DriverAction action, Instant at, Instant receivedAt,
            Result result, String reason) {
        return new LoggedAction(action.clientActionId(), driver.driverId(), driver.deviceId(), action.routeId(),
                action.stopId(), action.kind() == null ? "UNKNOWN" : action.kind(), json.writeValueAsString(action),
                at, receivedAt, result, reason);
    }

    private Instant effectiveTime(Instant deviceTime) {
        return effectiveTime(deviceTime, clock.instant());
    }

    private static Instant effectiveTime(Instant deviceTime, Instant now) {
        if (deviceTime == null || deviceTime.isAfter(now) || deviceTime.isBefore(now.minus(OLDEST_DEVICE_TIME))) {
            return now;
        }
        return deviceTime;
    }

    private void apply(DriverContext driver, DriverAction action, Instant at, OperatingSettings settings) {
        checkRanges(action);
        Kind kind = kindOf(action.kind());
        if (action.routeId() == null) {
            throw new InvalidDispatchException("Say which route the action is for");
        }
        Route route = dispatch.findRouteForUpdate(action.routeId())
                .filter(found -> found.driverId().equals(driver.driverId()))
                .orElseThrow(RouteNotFoundException::new);
        UUID organizationId = TenantContext.requireOrganizationId();
        switch (kind) {
            case START_ROUTE -> {
                Route started = route.started(at, action.odometerKm());
                if (started != route) {
                    save(started);
                    List<UUID> orderIds = dispatch.stopsOf(route.id()).stream()
                            .filter(stop -> stop.status().isOpen())
                            .flatMap(stop -> stop.orderIds().stream())
                            .toList();
                    // The plan was withdrawn while the driver was starting: its route is about to be deleted
                    if (!orders.markInTransit(orderIds).isEmpty()) {
                        throw new DispatchStateException("PLAN_WITHDRAWN",
                                "The office withdrew this route's plan; refresh the day");
                    }
                    events.publishEvent(new DispatchEvent.RouteStarted(organizationId, route.id(),
                            route.serviceDate(), route.driverId()));
                }
            }
            case ARRIVE -> {
                route.requireStarted();
                Stop stop = stopOnRoute(action, route);
                Stop arrived = stop.arrived(at);
                if (arrived != stop) {
                    saveStop(arrived);
                    events.publishEvent(new DispatchEvent.StopArrived(organizationId, route.id(),
                            route.serviceDate(), stop.id()));
                }
            }
            case DELIVER -> deliver(action, route, at, settings);
            case FAIL -> fail(action, route, at, settings);
            case SKIP -> {
                route.requireStarted();
                Stop stop = stopOnRoute(action, route);
                Stop skipped = stop.skipped();
                if (skipped != stop) {
                    saveStop(skipped);
                    events.publishEvent(new DispatchEvent.StopSkipped(organizationId, route.id(),
                            route.serviceDate(), stop.id()));
                }
            }
            case REPORT_INCIDENT -> {
                IncidentKind incidentKind = enumOf(IncidentKind.class, action.incidentKind(),
                        "Say what kind of incident it is");
                if (action.stopId() != null) {
                    stopOnRoute(action, route);
                }
                UUID incidentId = action.incidentId() == null ? action.clientActionId() : action.incidentId();
                Incident incident = new Incident(incidentId, route.id(), action.stopId(), incidentKind,
                        action.description(), action.photoIds(), point(action), IncidentStatus.OPEN, at, null, null,
                        null);
                if (incidentRepository.insertIncident(incident)) {
                    dispatch.touchRoute(route.id());
                    events.publishEvent(new DispatchEvent.IncidentReported(organizationId, route.id(),
                            route.serviceDate(), incidentId, incidentKind.name()));
                }
            }
            case CLOSE_CASH -> {
                if (action.cashCountedCents() == null) {
                    throw new InvalidDispatchException("Say how much cash was counted");
                }
                save(route.cashCounted(action.cashCountedCents(), action.notes(), at));
                events.publishEvent(new DispatchEvent.CashCounted(organizationId, route.id(), route.serviceDate(),
                        action.cashCountedCents()));
            }
            case START_BREAK -> {
                route.requireStarted();
                RouteBreak pause = new RouteBreak(action.clientActionId(), route.id(), at, null, point(action));
                if (dispatch.startBreak(pause)) {
                    dispatch.touchRoute(route.id());
                    events.publishEvent(new DispatchEvent.BreakStarted(organizationId, route.id(),
                            route.serviceDate(), at));
                }
            }
            // Our clock, not the phone's: a phone a minute behind would never catch up with the change it read
            case SEE_CHANGES -> dispatch.routeChangesSeen(route.id(), clock.instant());
            case CHECK_VEHICLE -> {
                if (route.status() == RouteStatus.COMPLETED) {
                    throw new DispatchStateException("ROUTE_COMPLETED", "The route is already finished");
                }
                List<CheckItem> failed = action.failedChecks().stream()
                        .map(item -> enumOf(CheckItem.class, item, "Say which item of the check was not right"))
                        .toList();
                VehicleCheck check = new VehicleCheck(action.clientActionId(), route.id(), route.vehicleId(), failed,
                        action.notes(), at);
                if (dispatch.saveVehicleCheck(check)) {
                    events.publishEvent(new DispatchEvent.VehicleChecked(organizationId, route.id(),
                            route.serviceDate(), check.failed().stream().map(Enum::name).toList(), check.notes()));
                }
            }
            // Ending a break that is not open changes nothing: the phone may send it twice after a lost answer
            case END_BREAK -> endBreak(route, at);
            case COMPLETE_ROUTE -> {
                // A driver who forgot to resume ends the break with the day
                endBreak(route, at);
                // Ending the break bumped the route's version: complete the route as it is now
                Route current = dispatch.findRouteForUpdate(route.id()).orElseThrow(RouteNotFoundException::new);
                save(current.completed(at, action.odometerKm(), dispatch.stopsOf(route.id())));
                events.publishEvent(new DispatchEvent.RouteCompleted(organizationId, route.id(),
                        route.serviceDate()));
            }
        }
    }

    private void endBreak(Route route, Instant at) {
        dispatch.endBreak(route.id(), at).ifPresent(ended -> {
            dispatch.touchRoute(route.id());
            events.publishEvent(new DispatchEvent.BreakEnded(TenantContext.requireOrganizationId(), route.id(),
                    route.serviceDate(), ended.startedAt(), ended.endedAt()));
        });
    }

    private void deliver(DriverAction action, Route route, Instant at, OperatingSettings settings) {
        route.requireStarted();
        Stop stop = stopOnRoute(action, route);
        if (settings.requirePhoto() && action.photoIds().isEmpty()) {
            throw new InvalidDispatchException("A photo of the delivery is required");
        }
        if (settings.requireSignature() && action.signatureId() == null) {
            throw new InvalidDispatchException("The signature of whoever received is required");
        }
        List<StopOrder> outcomes = action.orders().stream()
                .map(result -> new StopOrder(result.orderId(), null,
                        enumOf(OrderOutcome.class, result.outcome(), "Say how each order was delivered"),
                        result.reason()))
                .toList();
        Stop delivered = stop.delivered(at, outcomes);
        GeoPoint point = point(action);
        Integer distance = point == null ? null : (int) Math.round(point.distanceMetersTo(stop.point()));
        PaymentMethod method = action.paymentMethod() == null ? null
                : enumOf(PaymentMethod.class, action.paymentMethod(), "The payment method is not valid");
        Proof proof = new Proof(stop.id(), action.receivedBy(), action.signatureId(), action.photoIds(),
                action.returnedContainers() == null ? 0 : action.returnedContainers(),
                action.amountCollectedCents() == null ? 0 : action.amountCollectedCents(), method, point, distance,
                distance != null && distance > settings.geofenceRadiusMeters(), at, null, null);
        saveStop(delivered);
        proofRepository.insertProof(proof);
        for (StopOrder order : delivered.orders()) {
            orders.markOutcome(order.orderId(), switch (order.outcome()) {
                case DELIVERED -> OrderExecution.Outcome.DELIVERED;
                case PARTIALLY_DELIVERED -> OrderExecution.Outcome.PARTIALLY_DELIVERED;
                case REJECTED -> OrderExecution.Outcome.FAILED;
            }, "STOP_" + delivered.status().name());
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        if (delivered.status() == StopStatus.FAILED) {
            events.publishEvent(new DispatchEvent.StopFailed(organizationId, route.id(), route.serviceDate(),
                    stop.id(), delivered.failureReason().name()));
        } else {
            events.publishEvent(new DispatchEvent.StopCompleted(organizationId, route.id(), route.serviceDate(),
                    stop.id(), delivered.status().name(), proof.outsideGeofence()));
        }
    }

    private void fail(DriverAction action, Route route, Instant at, OperatingSettings settings) {
        route.requireStarted();
        Stop stop = stopOnRoute(action, route);
        FailureReason reason = enumOf(FailureReason.class, action.reason(), "Say why the stop failed");
        if (settings.requirePhoto() && action.photoIds().isEmpty()) {
            throw new InvalidDispatchException("A photo is required to report a failed stop");
        }
        Stop failed = stop.failed(at, reason, action.notes());
        GeoPoint point = point(action);
        Integer distance = point == null ? null : (int) Math.round(point.distanceMetersTo(stop.point()));
        saveStop(failed);
        proofRepository.insertProof(new Proof(stop.id(), null, null, action.photoIds(), 0, 0, null, point, distance,
                distance != null && distance > settings.geofenceRadiusMeters(), at, null, null));
        for (UUID orderId : failed.orderIds()) {
            orders.markOutcome(orderId, OrderExecution.Outcome.FAILED, "STOP_FAILED");
        }
        events.publishEvent(new DispatchEvent.StopFailed(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), stop.id(), reason.name()));
    }

    private Stop stopOnRoute(DriverAction action, Route route) {
        if (action.stopId() == null) {
            throw new InvalidDispatchException("Say which stop the action is for");
        }
        Stop stop = dispatch.findStopForUpdate(action.stopId()).orElseThrow(StopNotFoundException::new);
        if (!stop.routeId().equals(route.id())) {
            throw new DispatchStateException("STOP_REASSIGNED",
                    "The dispatcher moved this stop to another route; it is no longer yours");
        }
        if (stop.status() == StopStatus.CANCELLED) {
            throw new DispatchStateException("STOP_CANCELLED", "The dispatcher cancelled this stop");
        }
        return stop;
    }

    private void save(Route route) {
        if (!dispatch.updateRoute(route)) {
            throw new IllegalStateException("Route %s changed while it was locked".formatted(route.id()));
        }
    }

    private void saveStop(Stop stop) {
        if (!dispatch.updateStop(stop)) {
            throw new IllegalStateException("Stop %s changed while it was locked".formatted(stop.id()));
        }
        dispatch.touchRoute(stop.routeId());
    }

    private static GeoPoint point(DriverAction action) {
        if (action.latitude() == null || action.longitude() == null) {
            return null;
        }
        try {
            return new GeoPoint(action.latitude(), action.longitude());
        } catch (InvalidCoordinatesException e) {
            return null;
        }
    }

    private static Kind kindOf(String kind) {
        return enumOf(Kind.class, kind, "Unknown action " + kind);
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String value, String message) {
        if (value == null) {
            throw new InvalidDispatchException(message);
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw new InvalidDispatchException(message);
        }
    }
}
