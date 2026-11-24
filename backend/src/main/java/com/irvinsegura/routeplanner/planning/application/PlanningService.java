package com.irvinsegura.routeplanner.planning.application;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverConfigOverride;
import ai.timefold.solver.core.api.solver.SolverManager;
import ai.timefold.solver.core.api.solver.SolverStatus;
import ai.timefold.solver.core.api.solver.event.NewBestSolutionEvent;
import com.irvinsegura.routeplanner.geo.RouteGeometryProvider;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.orders.OrderPlanning;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.PlannableOrder;
import com.irvinsegura.routeplanner.planning.ExecutionSnapshotProvider;
import com.irvinsegura.routeplanner.planning.PlanPublished;
import com.irvinsegura.routeplanner.planning.PlanWithdrawn;
import com.irvinsegura.routeplanner.planning.application.PlanViews.PlanProgress;
import com.irvinsegura.routeplanner.planning.application.PlanViews.RouteGeometry;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioChanges;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioDetail;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioSummary;
import com.irvinsegura.routeplanner.planning.domain.model.PlanAssembler;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer.Explanation;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer;
import com.irvinsegura.routeplanner.planning.domain.model.PlanNotFoundException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanStateException;
import com.irvinsegura.routeplanner.planning.domain.model.PlannedRoute;
import com.irvinsegura.routeplanner.planning.domain.model.PlannedStop;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemDepot;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemShift;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemVisit;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioSolution;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.model.SkippedOrder;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingSolverConfig;
import com.irvinsegura.routeplanner.planning.domain.solver.TravelTimes;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Planning scenarios of the bound organization: snapshot, optimize in the background, explain, publish.
 * <p>
 * Optimizing runs on the solver's threads, where no organization is bound, so every save from there binds the
 * scenario's organization first. Jobs live in this process: after a restart a scenario may still say it is being
 * optimized, and stopping it puts it back to draft.
 */
@Service
public class PlanningService {

    public static final int DEFAULT_TIME_LIMIT_SECONDS = 30;

    private static final Logger log = LoggerFactory.getLogger(PlanningService.class);
    private static final long PROGRESS_INTERVAL_NANOS = Duration.ofMillis(500).toNanos();

    private final ScenarioRepository scenarios;
    private final ProblemBuilder problems;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final RouteGeometryProvider geometry;
    private final OrderPlanning orderPlanning;
    private final OrderQueries orderQueries;
    private final ExecutionSnapshotProvider execution;
    private final SolverManager<RoutePlan> solverManager;
    private final SolutionManager<RoutePlan, HardMediumSoftScore> solutionManager;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final MeterRegistry meters;
    // Optimizations running now, for the dashboard and the stuck-solver alert
    private final AtomicInteger activeSolves = new AtomicInteger();
    // The optimizer is shared by every organization and runs a few at once; past this many running or waiting, a new
    // one is turned away at once instead of waiting behind others until its time runs out
    static final int MAX_ACTIVE_SOLVES = 12;

    PlanningService(ScenarioRepository scenarios, ProblemBuilder problems, TravelMatrixProvider travel,
            TrafficProfiles traffic, RouteGeometryProvider geometry, OrderPlanning orderPlanning, OrderQueries orderQueries,
            ExecutionSnapshotProvider execution,
            SolverManager<RoutePlan> solverManager,
            SolutionManager<RoutePlan, HardMediumSoftScore> solutionManager, PlatformTransactionManager transactions,
            ApplicationEventPublisher events, Clock clock, MeterRegistry meters) {
        this.scenarios = scenarios;
        this.problems = problems;
        this.travel = travel;
        this.traffic = traffic;
        this.geometry = geometry;
        this.orderPlanning = orderPlanning;
        this.orderQueries = orderQueries;
        this.execution = execution;
        this.solverManager = solverManager;
        this.solutionManager = solutionManager;
        this.writes = new TransactionTemplate(transactions);
        this.reads = new TransactionTemplate(transactions);
        this.reads.setReadOnly(true);
        this.events = events;
        this.clock = clock;
        this.meters = meters;
        Gauge.builder("routeplanner.planning.solving", activeSolves, AtomicInteger::get)
                .description("Optimizations running now")
                .register(meters);
    }

    /**
     * @param depotId only that depot's vehicles; null for every depot
     * @param weightProfile null for BALANCED
     * @param timeLimitSeconds null for {@value #DEFAULT_TIME_LIMIT_SECONDS}
     */
    public record NewScenario(LocalDate serviceDate, UUID depotId, String name, WeightProfile weightProfile,
            Integer timeLimitSeconds) {
    }

    /**
     * A scenario with a snapshot of the day's orders and vehicles as they are now.
     */
    @Transactional
    public ScenarioDetail create(NewScenario command) {
        ScenarioProblem problem = problems.build(command.serviceDate(), command.depotId());
        PlanningScenario scenario = new PlanningScenario(Ids.newId(), command.serviceDate(), command.depotId(),
                command.name(), ScenarioStatus.DRAFT,
                command.weightProfile() == null ? WeightProfile.BALANCED : command.weightProfile(),
                command.timeLimitSeconds() == null ? DEFAULT_TIME_LIMIT_SECONDS : command.timeLimitSeconds(),
                problem, null, null, null, 0, clock.instant());
        scenarios.insert(scenario);
        return ScenarioDetail.of(scenario);
    }

    @Transactional(readOnly = true)
    public List<ScenarioSummary> list(LocalDate date) {
        return scenarios.findByDate(date).stream().map(ScenarioSummary::of).toList();
    }

    @Transactional(readOnly = true)
    public ScenarioDetail get(UUID id) {
        return ScenarioDetail.of(own(id));
    }

    /**
     * How the day's orders moved since the scenario's snapshot was taken: new pending orders, and for a draft the
     * orders that left the day (cancelled, moved to another day or already on the street).
     */
    @Transactional(readOnly = true)
    public ScenarioChanges changes(UUID id) {
        PlanningScenario scenario = own(id);
        Set<UUID> snapshot = snapshotOrderIds(scenario.problem());
        List<PlannableOrder> today = orderQueries.plannableOn(scenario.serviceDate());
        List<String> added = new ArrayList<>();
        Set<UUID> stillPlannable = new HashSet<>();
        for (PlannableOrder order : today) {
            stillPlannable.add(order.orderId());
            // A planned order outside the snapshot already rides on a route: it is not news for this scenario
            if (!order.planned() && !snapshot.contains(order.orderId())) {
                added.add(order.externalRef());
            }
        }
        int removed = scenario.status() == ScenarioStatus.DRAFT
                ? (int) snapshot.stream().filter(orderId -> !stillPlannable.contains(orderId)).count()
                : 0;
        boolean routesStarted = scenario.status() == ScenarioStatus.PUBLISHED && execution.hasStartedRoutes(id);
        return new ScenarioChanges(added.size(), added.stream().limit(ScenarioChanges.MAX_REFS).toList(), removed,
                routesStarted);
    }

    /**
     * Brings the scenario up to date with the day's orders and optimizes again from the plan it had: orders still
     * there keep their vehicle and place, new ones are fitted in. A draft is updated in place; a published plan
     * stays as it is and a new draft is made from it, to publish over it: once a driver started, the new draft
     * plans only the vehicles still in the depot.
     *
     * @return the scenario being optimized, which is a new one for a published plan; DRAFT if another scenario of the
     *         organization holds the optimizer
     */
    public ScenarioSummary refresh(UUID id) {
        PlanningScenario scenario = read(() -> own(id));
        if (scenario.status() != ScenarioStatus.DRAFT && scenario.status() != ScenarioStatus.PUBLISHED) {
            throw new PlanStateException("Only a draft or a published scenario can be updated; this one is "
                    + scenario.status());
        }
        ScenarioProblem fresh = read(() -> problems.build(scenario.serviceDate(), scenario.depotId()));
        ScenarioSolution carried = scenario.solution() == null ? null : carriedOver(scenario, fresh);
        UUID target;
        if (scenario.status() == ScenarioStatus.DRAFT) {
            PlanningScenario refreshed = scenario.refreshed(fresh, carried);
            write(() -> save(refreshed));
            target = id;
        } else {
            PlanningScenario successor = scenario.successor(Ids.newId(), fresh, carried, clock.instant());
            write(() -> scenarios.insert(successor));
            target = successor.id();
        }
        try {
            return solve(target);
        } catch (PlanStateException e) {
            // Another scenario holds the optimizer: the update is kept and can be optimized later
            log.info("Scenario {} was updated but not optimized: {}", target, e.getMessage());
            return read(() -> ScenarioSummary.of(own(target)));
        }
    }

    /**
     * Starts optimizing in the background, from the current plan if there is one; follow it with {@link PlanProgress}
     * events or by reading the scenario.
     */
    public ScenarioSummary solve(UUID id) {
        UUID organizationId = TenantContext.requireOrganizationId();
        if (activeSolves.get() >= MAX_ACTIVE_SOLVES) {
            throw new PlanStateException("PLANNER_BUSY", "The optimizer is busy; try again in a minute");
        }
        PlanningScenario scenario = read(() -> own(id));
        PlanningScenario solving = scenario.startedSolving();
        ScenarioProblem problem = scenario.problem();
        // The routing engine may take a while: ask before taking the solving slot
        RoutePlan plan = PlanAssembler.toRoutePlan(problem, travelTimes(scenario, problem), scenario.weightProfile(),
                scenario.solution());
        write(() -> save(solving));
        Duration limit = Duration.ofSeconds(scenario.timeLimitSeconds());
        // Timefold takes whole milliseconds; a third of the limit without improvement means it has settled
        Duration unimproved = Duration.ofSeconds(scenario.timeLimitSeconds() / 3 + 2);
        try {
            solverManager.solveBuilder()
                    .withProblemId(id)
                    .withProblem(plan)
                    .withBestSolutionEventConsumer(new ProgressSaver(organizationId, id, problem))
                    .withFinalBestSolutionEventConsumer(event -> finished(organizationId, id, problem,
                            event.solution()))
                    .withExceptionHandler((problemId, error) -> solveFailed(organizationId, id, error))
                    .withConfigOverride(new SolverConfigOverride().withTerminationConfig(
                            RoutingSolverConfig.termination(limit, unimproved)))
                    .run();
            activeSolves.incrementAndGet();
        } catch (RuntimeException e) {
            write(() -> scenarios.finishSolving(id, null));
            throw e;
        }
        events.publishEvent(PlanProgress.of(organizationId, id, ScenarioStatus.SOLVING, scenario.solution(), null));
        return read(() -> ScenarioSummary.of(own(id)));
    }

    /**
     * Stops optimizing; the best plan found so far stays.
     */
    public ScenarioSummary stop(UUID id) {
        PlanningScenario scenario = read(() -> own(id));
        if (scenario.status() != ScenarioStatus.SOLVING) {
            throw new PlanStateException("The scenario is not being optimized");
        }
        if (solverManager.getSolverStatus(id) == SolverStatus.NOT_SOLVING) {
            // Nothing runs it in this process (it was left over by a restart)
            write(() -> scenarios.finishSolving(id, null));
            events.publishEvent(PlanProgress.of(TenantContext.requireOrganizationId(), id, ScenarioStatus.DRAFT,
                    scenario.solution(), null));
        } else {
            solverManager.terminateEarly(id);
        }
        return read(() -> ScenarioSummary.of(own(id)));
    }

    /**
     * Why orders were left out of the plan and which hard rules it breaks.
     */
    public Explanation explanation(UUID id) {
        PlanningScenario scenario = read(() -> own(id));
        RoutePlan plan = solvedPlan(scenario);
        return PlanExplainer.explain(plan, scenario.problem());
    }

    /**
     * Each used vehicle's line on the map.
     */
    public List<RouteGeometry> geometry(UUID id) {
        PlanningScenario scenario = read(() -> own(id));
        ScenarioSolution solution = requireSolution(scenario);
        ScenarioProblem problem = scenario.problem();
        Map<UUID, GeoPoint> depots = new HashMap<>();
        for (ProblemDepot depot : problem.depots()) {
            depots.put(depot.id(), new GeoPoint(depot.latitude(), depot.longitude()));
        }
        Map<UUID, ProblemShift> shiftOfVehicle = new HashMap<>();
        for (ProblemShift shift : problem.shifts()) {
            shiftOfVehicle.putIfAbsent(shift.vehicleId(), shift);
        }
        Map<String, ProblemVisit> visits = visitsById(problem);
        List<RouteGeometry> lines = new ArrayList<>();
        for (PlannedRoute route : solution.routes()) {
            if (route.stops().isEmpty()) {
                continue;
            }
            ProblemShift shift = shiftOfVehicle.get(route.vehicleId());
            List<GeoPoint> waypoints = new ArrayList<>();
            waypoints.add(depots.get(shift.depotId()));
            for (PlannedStop stop : route.stops()) {
                waypoints.add(PlanViews.pointOf(visits.get(stop.visitId())));
            }
            waypoints.add(depots.get(shift.endDepotId()));
            lines.add(new RouteGeometry(route.vehicleId(), geometry.geometry(waypoints)));
        }
        return lines;
    }

    /**
     * Makes the plan the plan of the day: its orders become planned. A plan already published for the same day and
     * depot is replaced in the same step: whole while no driver started one of its routes, otherwise only its routes
     * still in the depot, and it stays as REPLACED with those on the street. The new plan may not use a vehicle that
     * already went out.
     *
     * <p>A day is planned either for all depots at once or depot by depot, not both: a plan of all depots replaces
     * every depot's plan of the day, and a depot's plan cannot be published over one of all depots. Depot plans of
     * the same day share the orders, so a plan may not take an order another depot's published plan already carries.
     */
    @Transactional
    public ScenarioSummary publish(UUID id, UUID publishedBy) {
        PlanningScenario scenario = own(id);
        scenarios.lockDay(scenario.serviceDate());
        PlanningScenario published = scenario.published(publishedBy, clock.instant());
        List<PlanningScenario> others = scenarios.findPublishedOn(scenario.serviceDate()).stream()
                .filter(other -> !other.id().equals(id))
                .toList();
        List<PlanningScenario> current = replacedBy(scenario, others);
        Set<UUID> carried = new HashSet<>(assignedOrderIds(published));
        long elsewhere = others.stream()
                .filter(other -> !current.contains(other))
                .flatMap(other -> assignedOrderIds(other).stream())
                .filter(carried::contains)
                .count();
        if (elsewhere > 0) {
            throw new PlanStateException("ORDERS_ON_ANOTHER_PLAN", ("%d orders of this plan are already on the "
                    + "published plan of another depot; update the scenario so it leaves them out").formatted(elsewhere));
        }
        Set<UUID> onTheStreet = execution.vehiclesOnTheStreet(scenario.serviceDate());
        List<String> taken = published.solution().routes().stream()
                .filter(route -> !route.stops().isEmpty() && onTheStreet.contains(route.vehicleId()))
                .map(route -> vehicleName(scenario.problem(), route.vehicleId()))
                .toList();
        if (!taken.isEmpty()) {
            throw new PlanStateException(("%s already went out on a route of the day; update the scenario so it "
                    + "plans only the vehicles still in the depot").formatted(String.join(", ", taken)));
        }
        for (PlanningScenario replaced : current) {
            if (execution.lockStartedRoutes(replaced.id())) {
                // Its routes on the street go on under it; the ones still in the depot give way to the new plan
                save(replaced.replacedInPart());
                releaseOrders(replaced);
            } else {
                withdraw(replaced);
            }
        }
        save(published);
        List<UUID> orderIds = assignedOrderIds(published);
        orderPlanning.markPlanned(published.serviceDate(), orderIds);
        events.publishEvent(new PlanPublished(TenantContext.requireOrganizationId(), id, published.serviceDate(),
                published.depotId(), orderIds));
        return ScenarioSummary.of(own(id));
    }

    /**
     * Withdraws a published plan: it becomes a draft and its orders pending again. Once a driver started one of its
     * routes it stays published.
     */
    @Transactional
    public ScenarioSummary unpublish(UUID id) {
        PlanningScenario scenario = own(id);
        if (execution.lockStartedRoutes(id)) {
            throw new PlanStateException("A driver already started a route of this plan; it can no longer be withdrawn");
        }
        withdraw(scenario);
        return ScenarioSummary.of(own(id));
    }

    // The plans of the day that publishing this one replaces
    private static List<PlanningScenario> replacedBy(PlanningScenario scenario, List<PlanningScenario> published) {
        if (scenario.depotId() == null) {
            return published;
        }
        if (published.stream().anyMatch(other -> other.depotId() == null)) {
            throw new PlanStateException("PLAN_FOR_ALL_DEPOTS", "The day already has a published plan for all "
                    + "depots; publish a plan for all depots over it, or withdraw it before planning depot by depot");
        }
        return published.stream().filter(other -> scenario.depotId().equals(other.depotId())).toList();
    }

    private void withdraw(PlanningScenario scenario) {
        save(scenario.unpublished());
        releaseOrders(scenario);
    }

    // Planned orders go back to pending, those added to its routes after publishing too; orders in transit on a
    // route that started stay as they are. Its routes still in the depot are deleted once this commits.
    private void releaseOrders(PlanningScenario scenario) {
        Set<UUID> orderIds = new LinkedHashSet<>(assignedOrderIds(scenario));
        orderIds.addAll(execution.orderIdsOnRoutes(scenario.id()));
        orderPlanning.markUnplanned(orderIds);
        events.publishEvent(new PlanWithdrawn(TenantContext.requireOrganizationId(), scenario.id(),
                scenario.serviceDate()));
    }

    private static String vehicleName(ScenarioProblem problem, UUID vehicleId) {
        return problem.shifts().stream()
                .filter(shift -> shift.vehicleId().equals(vehicleId))
                .map(ProblemShift::vehicleName)
                .findFirst()
                .orElse("A vehicle");
    }

    @Transactional
    public void archive(UUID id) {
        save(own(id).archived());
    }

    private PlanningScenario own(UUID id) {
        return scenarios.findById(id).orElseThrow(PlanNotFoundException::new);
    }

    private void save(PlanningScenario scenario) {
        if (!scenarios.update(scenario)) {
            throw new PlanStateException("The scenario changed meanwhile; reload it and try again");
        }
    }

    private RoutePlan solvedPlan(PlanningScenario scenario) {
        ScenarioSolution solution = requireSolution(scenario);
        RoutePlan plan = PlanAssembler.toRoutePlan(scenario.problem(), travelTimes(scenario, scenario.problem()),
                scenario.weightProfile(), solution);
        solutionManager.update(plan);
        return plan;
    }

    private static ScenarioSolution requireSolution(PlanningScenario scenario) {
        if (scenario.solution() == null) {
            throw new PlanStateException("Optimize the scenario first");
        }
        return scenario.solution();
    }

    private TravelTimes travelTimes(PlanningScenario scenario, ScenarioProblem problem) {
        return ScenarioTravel.of(travel, traffic, problem, scenario.serviceDate());
    }

    // The old plan laid over the new snapshot and scored: what left the day drops out, what is new waits unassigned
    private ScenarioSolution carriedOver(PlanningScenario scenario, ScenarioProblem fresh) {
        RoutePlan plan = PlanAssembler.toRoutePlan(fresh, travelTimes(scenario, fresh), scenario.weightProfile(),
                scenario.solution());
        solutionManager.update(plan);
        return PlanAssembler.toSolution(plan, fresh, true);
    }

    private static Set<UUID> snapshotOrderIds(ScenarioProblem problem) {
        Set<UUID> ids = new HashSet<>();
        problem.visits().forEach(visit -> ids.addAll(visit.orderIds()));
        problem.skipped().stream().map(SkippedOrder::orderId).forEach(ids::add);
        return ids;
    }

    static List<UUID> assignedOrderIds(PlanningScenario scenario) {
        Map<String, ProblemVisit> visits = visitsById(scenario.problem());
        return scenario.solution().routes().stream()
                .flatMap(route -> route.stops().stream())
                .flatMap(stop -> visits.get(stop.visitId()).orderIds().stream())
                .toList();
    }

    private static Map<String, ProblemVisit> visitsById(ScenarioProblem problem) {
        Map<String, ProblemVisit> visits = new HashMap<>();
        problem.visits().forEach(visit -> visits.put(visit.id(), visit));
        return visits;
    }

    private void finished(UUID organizationId, UUID id, ScenarioProblem problem, RoutePlan plan) {
        activeSolves.decrementAndGet();
        countSolve("finished");
        try {
            ScenarioSolution solution = PlanAssembler.toSolution(plan, problem, true);
            TenantContext.runAs(organizationId, () -> write(() -> scenarios.finishSolving(id, solution)));
            events.publishEvent(PlanProgress.of(organizationId, id, ScenarioStatus.DRAFT, solution, null));
        } catch (RuntimeException e) {
            failed(organizationId, id, e);
        }
    }

    private void solveFailed(UUID organizationId, UUID id, Throwable error) {
        activeSolves.decrementAndGet();
        countSolve("failed");
        failed(organizationId, id, error);
    }

    /** {@code routeplanner.planning.solves{outcome}}. */
    private void countSolve(String outcome) {
        Counter.builder("routeplanner.planning.solves")
                .description("Finished optimizations by outcome")
                .tag("outcome", outcome)
                .register(meters)
                .increment();
    }

    private void failed(UUID organizationId, UUID id, Throwable error) {
        log.error("Optimizing scenario {} failed", id, error);
        try {
            TenantContext.runAs(organizationId, () -> write(() -> scenarios.finishSolving(id, null)));
        } catch (RuntimeException e) {
            log.error("Could not put scenario {} back to draft", id, e);
        }
        events.publishEvent(PlanProgress.of(organizationId, id, ScenarioStatus.DRAFT, null,
                "The optimization failed; try again"));
    }

    private <T> T read(Supplier<T> action) {
        return reads.execute(status -> action.get());
    }

    private void write(Runnable action) {
        writes.executeWithoutResult(status -> action.run());
    }

    /**
     * Keeps the best plan as it improves, at most twice a second: the solver may find hundreds per second early on.
     * Runs on the solver's consumer thread, one event at a time.
     */
    private final class ProgressSaver implements Consumer<NewBestSolutionEvent<RoutePlan>> {

        private final UUID organizationId;
        private final UUID id;
        private final ScenarioProblem problem;
        private long lastSaved;
        private boolean saved;

        ProgressSaver(UUID organizationId, UUID id, ScenarioProblem problem) {
            this.organizationId = organizationId;
            this.id = id;
            this.problem = problem;
        }

        @Override
        public void accept(NewBestSolutionEvent<RoutePlan> event) {
            long now = System.nanoTime();
            if (saved && now - lastSaved < PROGRESS_INTERVAL_NANOS) {
                return;
            }
            saved = true;
            lastSaved = now;
            try {
                ScenarioSolution solution = PlanAssembler.toSolution(event.solution(), problem, false);
                TenantContext.runAs(organizationId, () -> write(() -> scenarios.saveProgress(id, solution)));
                events.publishEvent(PlanProgress.of(organizationId, id, ScenarioStatus.SOLVING, solution, null));
            } catch (RuntimeException e) {
                log.warn("Could not save the progress of scenario {}", id, e);
            }
        }
    }
}
