package com.irvinsegura.routeplanner.sales.application;

import com.irvinsegura.routeplanner.analytics.DemandForecasts;
import com.irvinsegura.routeplanner.analytics.DemandForecasts.ExpectedOrder;
import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.FleetQueries.SalesRep;
import com.irvinsegura.routeplanner.fleet.FleetQueries.WorkHours;
import com.irvinsegura.routeplanner.orders.OrderIntake;
import com.irvinsegura.routeplanner.orders.OrderIntake.CapturedOrder;
import com.irvinsegura.routeplanner.orders.OrderIntake.OrderCapture;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.VisitSequencer;
import com.irvinsegura.routeplanner.planning.VisitSequencer.Route;
import com.irvinsegura.routeplanner.planning.VisitSequencer.Sequence;
import com.irvinsegura.routeplanner.planning.VisitSequencer.Stop;
import com.irvinsegura.routeplanner.planning.VisitSequencer.StopTime;
import com.irvinsegura.routeplanner.planning.VisitSequencer.Window;
import com.irvinsegura.routeplanner.planning.VisitSequencer.Worker;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.InvalidSalesRequestException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesConflictException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesNotFoundException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.SalesVisit;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.VisitStatus;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import com.irvinsegura.routeplanner.sales.domain.port.SalesRouteRepository;
import com.irvinsegura.routeplanner.sales.domain.port.SalesRouteRepository.RepVisit;
import com.irvinsegura.routeplanner.sales.domain.port.VisitPlanRepository;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The reps' days: the stores due on a date, ordered into one route per rep, and what each visit ended in. An order a
 * rep takes enters the orders module for the next delivery day under the visit's reference, so sending it again
 * changes it instead of adding another.
 */
@Service
public class PresalesService {

    public static final int MAX_BATCH = 100;
    /** Orders taken on a visit are delivered the next day, or on Monday when taken on Saturday. */
    static final DayOfWeek NO_DELIVERIES = DayOfWeek.SUNDAY;
    private static final Duration SOLVE_PER_REP = Duration.ofSeconds(3);
    private static final String REF_PREFIX = "PV-";
    private static final DateTimeFormatter REF_DAY = DateTimeFormatter.ofPattern("yyMMdd");

    private final VisitPlanRepository plans;
    private final SalesRouteRepository routes;
    private final FleetQueries fleet;
    private final CustomerQueries customers;
    private final VisitSequencer sequencer;
    private final OrderIntake orders;
    private final DemandForecasts forecasts;
    private final Organizations organizations;
    private final TransactionTemplate transactions;
    private final Clock clock;

    PresalesService(VisitPlanRepository plans, SalesRouteRepository routes, FleetQueries fleet,
            CustomerQueries customers, VisitSequencer sequencer, OrderIntake orders, DemandForecasts forecasts,
            Organizations organizations, PlatformTransactionManager transactionManager, Clock clock) {
        this.plans = plans;
        this.routes = routes;
        this.fleet = fleet;
        this.customers = customers;
        this.sequencer = sequencer;
        this.orders = orders;
        this.forecasts = forecasts;
        this.organizations = organizations;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Builds the reps' routes for the date from the visit plans due that day, replacing those already built.
     *
     * @throws SalesConflictException once a visit of the day has an outcome
     */
    public DayView build(LocalDate date) {
        if (date.isBefore(today())) {
            throw new InvalidSalesRequestException("INVALID_SALES_DAY", "Routes are built for today or later");
        }
        DayDraft draft = transactions.execute(status -> {
            checkNotStarted(date);
            return draft(date);
        });
        // The routing engine may take a while: outside any transaction
        Sequence sequence = draft.stops().isEmpty() ? new Sequence(Map.of(), List.of())
                : sequencer.sequence(draft.workers(), draft.stops(), SOLVE_PER_REP);
        Instant now = clock.instant();
        List<SalesRoute> built = new ArrayList<>();
        for (Worker worker : draft.workers()) {
            List<VisitPlan> due = draft.dueByRep().getOrDefault(worker.id(), List.of());
            if (due.isEmpty()) {
                continue;
            }
            UUID routeId = Ids.newId();
            Route route = sequence.routes().get(worker.id());
            Map<String, VisitPlan> byLocation = due.stream()
                    .collect(Collectors.toMap(plan -> plan.locationId().toString(), Function.identity()));
            List<SalesVisit> visits = new ArrayList<>();
            int position = 1;
            if (route != null) {
                for (StopTime stop : route.stops()) {
                    VisitPlan plan = byLocation.remove(stop.stopId());
                    visits.add(new SalesVisit(Ids.newId(), routeId, plan.locationId(), plan.customerId(), position++,
                            stop.arrives(), stop.departs(), VisitStatus.PENDING, null, null, null, null, null));
                }
            }
            byLocation.values().stream()
                    .sorted(Comparator.comparing(VisitPlan::locationId))
                    .forEach(plan -> visits.add(new SalesVisit(Ids.newId(), routeId, plan.locationId(),
                            plan.customerId(), null, null, null, VisitStatus.PENDING, null, null, null, null, null)));
            built.add(new SalesRoute(routeId, date, UUID.fromString(worker.id()),
                    route == null ? null : route.leaves(), route == null ? null : route.returns(),
                    route == null ? 0 : route.distanceMeters(), now, visits));
        }
        transactions.executeWithoutResult(status -> {
            checkNotStarted(date);
            routes.replaceDay(date, built);
        });
        return day(date);
    }

    /** The reps' routes on the date and how their visits went. */
    public DayView day(LocalDate date) {
        return transactions.execute(status -> {
            List<SalesRoute> day = routes.day(date);
            Map<UUID, SalesRep> reps = reps();
            Map<UUID, LocationDetails> locations = locations(day);
            List<RouteView> views = day.stream()
                    .map(route -> routeView(route, reps.get(route.repId()), locations, Map.of()))
                    .sorted(Comparator.comparing(RouteView::repName, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            long due = 0;
            long ordered = 0;
            long noOrder = 0;
            long unscheduled = 0;
            for (SalesRoute route : day) {
                for (SalesVisit visit : route.visits()) {
                    due++;
                    ordered += visit.status() == VisitStatus.ORDERED ? 1 : 0;
                    noOrder += visit.status() == VisitStatus.NO_ORDER ? 1 : 0;
                    unscheduled += visit.sequence() == null ? 1 : 0;
                }
            }
            return new DayView(date, deliveryDayAfter(date), (int) due, (int) ordered, (int) noOrder,
                    (int) unscheduled, views);
        });
    }

    /** The rep's route today, each store with what it will probably order, to start the order from. */
    public RepDay today(UUID repId) {
        LocalDate today = today();
        return transactions.execute(status -> {
            SalesRep rep = rep(repId);
            OperatingSettings settings = settings();
            LocalDate delivery = deliveryDayAfter(today);
            RouteView route = routes.route(today, repId)
                    .map(found -> {
                        Map<UUID, LocationDetails> locations = locations(List.of(found));
                        Map<UUID, ExpectedOrder> expected = forecasts.expected(delivery,
                                found.visits().stream().map(SalesVisit::locationId).toList());
                        return routeView(found, rep, locations, expected);
                    })
                    .orElse(null);
            return new RepDay(today, delivery, settings.capacityDimensions(), settings.capacityUnits(), route);
        });
    }

    /**
     * Applies what the rep app sends, each action on its own: one that fails does not hold back the others, and one
     * sent again is reported as a duplicate without applying it twice.
     */
    public List<ActionResult> record(UUID repId, List<SalesAction> actions) {
        if (actions.size() > MAX_BATCH) {
            throw new InvalidSalesRequestException("BATCH_TOO_LARGE", "Send at most %d actions at a time"
                    .formatted(MAX_BATCH));
        }
        transactions.executeWithoutResult(status -> rep(repId));
        List<ActionResult> results = new ArrayList<>();
        for (SalesAction action : actions) {
            try {
                results.add(transactions.execute(status -> apply(repId, action)));
            } catch (DomainException e) {
                results.add(ActionResult.rejected(action.id(), e.getMessage()));
            }
        }
        return results;
    }

    private ActionResult apply(UUID repId, SalesAction action) {
        Instant now = clock.instant();
        if (!routes.firstTime(action.id(), repId, now)) {
            return new ActionResult(action.id(), ActionStatus.DUPLICATE, null, null);
        }
        RepVisit found = routes.lockVisit(action.visitId())
                .filter(visit -> visit.repId().equals(repId))
                .orElseThrow(() -> new SalesNotFoundException("SALES_VISIT_NOT_FOUND", "Visit not found"));
        SalesVisit visit = found.visit();
        LocalDate delivery = deliveryDayAfter(found.visitDate());
        if (found.visitDate().isAfter(today()) || delivery.isBefore(today())) {
            throw new InvalidSalesRequestException("SALES_VISIT_CLOSED",
                    "Visits are recorded on their day, until their orders go out");
        }
        return switch (action.type()) {
            case ORDER -> {
                List<Long> quantities = quantities(action.quantities());
                CapturedOrder order = orders.capture(new OrderCapture(orderRef(visit, delivery), visit.customerId(),
                        visit.locationId(), delivery, quantities, action.amountDueCents(), action.notes()));
                routes.record(visit.id(), VisitStatus.ORDERED, null, order.orderId(), order.externalRef(), delivery,
                        now);
                yield new ActionResult(action.id(), ActionStatus.APPLIED, null, order.orderId());
            }
            case NO_ORDER -> {
                String reason = action.reason() == null || action.reason().isBlank() ? null : action.reason().strip();
                if (reason != null && reason.length() > 200) {
                    throw new InvalidSalesRequestException("INVALID_SALES_ACTION",
                            "Keep the reason under 200 characters");
                }
                if (visit.orderRef() != null) {
                    orders.withdraw(visit.orderRef(), reason == null ? "No order at the pre-sales visit" : reason);
                }
                routes.record(visit.id(), VisitStatus.NO_ORDER, reason, null, null, null, now);
                yield new ActionResult(action.id(), ActionStatus.APPLIED, null, null);
            }
        };
    }

    /**
     * The visit's order keeps its reference while it changes. A new one is the delivery day and its number that day,
     * like PV-261116-007: short enough to read over the phone. Retries never reach here twice (the action is already
     * recorded) and this runs in the transaction that saves the reference on the visit, so a number is never reused.
     * Once withdrawn, the cancelled order keeps its reference and an order taken after all gets a new one.
     */
    private String orderRef(SalesVisit visit, LocalDate delivery) {
        if (visit.orderRef() != null) {
            return visit.orderRef();
        }
        return REF_PREFIX + delivery.format(REF_DAY) + "-%03d".formatted(routes.nextOrderNumber(delivery));
    }

    private List<Long> quantities(List<Long> quantities) {
        int dimensions = settings().dimensionCount();
        if (quantities == null || quantities.size() != dimensions) {
            throw new InvalidSalesRequestException("INVALID_SALES_ACTION",
                    "An order has one quantity per capacity dimension (%d)".formatted(dimensions));
        }
        if (quantities.stream().anyMatch(quantity -> quantity == null || quantity < 0)
                || quantities.stream().allMatch(quantity -> quantity == 0)) {
            throw new InvalidSalesRequestException("INVALID_SALES_ACTION",
                    "An order needs quantities of zero or more, and at least one above zero");
        }
        return quantities;
    }

    private record DayDraft(List<Worker> workers, List<Stop> stops, Map<String, List<VisitPlan>> dueByRep) {
    }

    private DayDraft draft(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        Map<UUID, SalesRep> working = new LinkedHashMap<>();
        fleet.salesReps().stream().filter(rep -> rep.worksOn(day)).forEach(rep -> working.put(rep.id(), rep));
        List<VisitPlan> due = plans.all().stream()
                .filter(plan -> plan.dueOn(date) && working.containsKey(plan.repId()))
                .toList();
        Map<UUID, LocationDetails> locations = customers.activeLocations(
                due.stream().map(VisitPlan::locationId).toList());
        Map<String, List<VisitPlan>> dueByRep = new HashMap<>();
        List<Stop> stops = new ArrayList<>();
        for (VisitPlan plan : due) {
            LocationDetails location = locations.get(plan.locationId());
            if (location == null) {
                continue;
            }
            dueByRep.computeIfAbsent(plan.repId().toString(), rep -> new ArrayList<>()).add(plan);
            if (location.point() != null) {
                stops.add(new Stop(plan.locationId().toString(), plan.repId().toString(), location.point(),
                        location.windowsOn(day).stream()
                                .map(window -> new Window(window.opens(), window.closes()))
                                .toList(),
                        plan.visitMinutes() * 60));
            }
        }
        List<Worker> workers = new ArrayList<>();
        for (SalesRep rep : working.values()) {
            List<Stop> own = stops.stream().filter(stop -> stop.workerId().equals(rep.id().toString())).toList();
            if (own.isEmpty() && !dueByRep.containsKey(rep.id().toString())) {
                continue;
            }
            WorkHours hours = rep.shifts().get(day);
            workers.add(new Worker(rep.id().toString(), start(rep, own), hours.starts(), hours.ends(),
                    rep.maxWorkMinutes()));
        }
        return new DayDraft(workers, stops, dueByRep);
    }

    // The rep's depot, or the middle of their stores when they have none
    private static GeoPoint start(SalesRep rep, List<Stop> stops) {
        if (rep.homeDepot() != null && rep.homeDepot().point() != null) {
            return rep.homeDepot().point();
        }
        if (stops.isEmpty()) {
            return new GeoPoint(0, 0);
        }
        double latitude = stops.stream().mapToDouble(stop -> stop.point().latitude()).average().orElse(0);
        double longitude = stops.stream().mapToDouble(stop -> stop.point().longitude()).average().orElse(0);
        return new GeoPoint(latitude, longitude);
    }

    private void checkNotStarted(LocalDate date) {
        if (routes.anyRecorded(date)) {
            throw new SalesConflictException("SALES_DAY_STARTED",
                    "The reps already recorded visits on this day, so its routes stay as they are");
        }
    }

    private RouteView routeView(SalesRoute route, SalesRep rep, Map<UUID, LocationDetails> locations,
            Map<UUID, ExpectedOrder> expected) {
        List<VisitView> visits = route.visits().stream()
                .map(visit -> {
                    LocationDetails location = locations.get(visit.locationId());
                    ExpectedOrder order = expected.get(visit.locationId());
                    return new VisitView(visit.id(), visit.sequence(), visit.arrivesAt(), visit.departsAt(),
                            visit.status(), visit.noOrderReason(), visit.orderId(), visit.deliveryDate(),
                            visit.locationId(), visit.customerId(),
                            location == null ? null : location.customerCode(),
                            location == null ? null : location.customerName(),
                            location == null ? null : location.label(),
                            location == null ? null : location.address(),
                            location == null ? null : location.point(),
                            location == null ? null : location.phone(),
                            order == null ? null : order.quantities(),
                            order == null ? null : order.confidence());
                })
                .toList();
        return new RouteView(route.id(), route.repId(), rep == null ? null : rep.fullName(), route.leavesAt(),
                route.returnsAt(), route.distanceMeters(), visits);
    }

    private Map<UUID, LocationDetails> locations(List<SalesRoute> day) {
        return customers.locations(day.stream()
                .flatMap(route -> route.visits().stream())
                .map(SalesVisit::locationId)
                .toList());
    }

    private SalesRep rep(UUID repId) {
        return fleet.salesRep(repId).orElseThrow(() -> new SalesNotFoundException("NOT_A_SALES_REP",
                "Only sales reps have pre-sales routes"));
    }

    private Map<UUID, SalesRep> reps() {
        return fleet.salesReps().stream().collect(Collectors.toMap(SalesRep::id, Function.identity()));
    }

    private OperatingSettings settings() {
        return organizations.operatingSettings(TenantContext.requireOrganizationId());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(settings().timeZone()));
    }

    static LocalDate deliveryDayAfter(LocalDate date) {
        LocalDate next = date.plusDays(1);
        return next.getDayOfWeek() == NO_DELIVERIES ? next.plusDays(1) : next;
    }

    public enum ActionType {
        ORDER, NO_ORDER
    }

    public enum ActionStatus {
        APPLIED, DUPLICATE, REJECTED
    }

    /**
     * @param id made by the app, so a batch sent again after losing signal is not applied twice
     * @param quantities for ORDER, per capacity dimension of the organization, in base units
     * @param amountDueCents for ORDER, what the driver collects on delivery; null for nothing
     * @param reason for NO_ORDER, why the store did not order
     */
    public record SalesAction(UUID id, UUID visitId, ActionType type, List<Long> quantities, Long amountDueCents,
            String notes, String reason) {
    }

    public record ActionResult(UUID id, ActionStatus status, String message, UUID orderId) {

        static ActionResult rejected(UUID id, String message) {
            return new ActionResult(id, ActionStatus.REJECTED, message, null);
        }
    }

    /**
     * @param deliveryDate when the orders taken that day are delivered
     * @param unscheduled visits that did not fit their rep's day; the rep may still make them
     */
    public record DayView(LocalDate date, LocalDate deliveryDate, int visits, int ordered, int noOrder,
            int unscheduled, List<RouteView> routes) {
    }

    public record RouteView(UUID id, UUID repId, String repName, LocalTime leavesAt, LocalTime returnsAt,
            long distanceMeters, List<VisitView> visits) {
    }

    /**
     * @param sequence null for a visit that did not fit the day
     * @param expected what the store will probably order for the delivery day, per capacity dimension; null when
     *        it is not expected to order
     * @param confidence HIGH, MEDIUM or LOW, with {@code expected}
     */
    public record VisitView(UUID id, Integer sequence, LocalTime arrivesAt, LocalTime departsAt, VisitStatus status,
            String noOrderReason, UUID orderId, LocalDate deliveryDate, UUID locationId, UUID customerId,
            String customerCode, String customerName, String label, String address, GeoPoint point, String phone,
            List<Long> expected, String confidence) {
    }

    /**
     * @param route null when the rep has no route today
     */
    public record RepDay(LocalDate date, LocalDate deliveryDate, List<String> dimensions, List<String> units,
            RouteView route) {
    }
}
