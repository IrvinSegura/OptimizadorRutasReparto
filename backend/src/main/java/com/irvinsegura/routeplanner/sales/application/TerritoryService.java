package com.irvinsegura.routeplanner.sales.application;

import ai.timefold.solver.core.api.solver.SolverConfigOverride;
import ai.timefold.solver.core.api.solver.SolverManager;
import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.FleetQueries.SalesRep;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.InvalidSalesRequestException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesConflictException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesNotFoundException;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Assignment;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Status;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import com.irvinsegura.routeplanner.sales.domain.port.TerritoryPlanRepository;
import com.irvinsegura.routeplanner.sales.domain.port.VisitPlanRepository;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryPlace;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryRep;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySeed;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolverConfig;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryVisit;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Draws the territory: which rep visits each store and on which days of the four-week cycle. Solving runs in the
 * background from the current assignment, so a second run only moves what is worth moving; the panel polls the plan
 * and a planner applies it when it looks right.
 */
@Service
public class TerritoryService {

    private static final Logger log = LoggerFactory.getLogger(TerritoryService.class);
    /** A plan still solving this long after its limit was cut off, e.g. by a restart. */
    private static final Duration STALE_AFTER = Duration.ofMinutes(2);
    /** As many plans as the optimizer draws at once (TerritorySolverConfiguration). */
    static final int SOLVER_SLOTS = 1;
    private static final int RECENT = 10;

    private final VisitPlanRepository visitPlans;
    private final TerritoryPlanRepository territories;
    private final FleetQueries fleet;
    private final CustomerQueries customers;
    private final SolverManager<TerritorySolution> solverManager;
    /** The plans the optimizer is drawing now, of any organization; at most {@link #SOLVER_SLOTS}. */
    private final Set<UUID> solving = new HashSet<>();
    private final TransactionTemplate transactions;
    private final Clock clock;

    TerritoryService(VisitPlanRepository visitPlans, TerritoryPlanRepository territories, FleetQueries fleet,
            CustomerQueries customers, SolverManager<TerritorySolution> solverManager,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.visitPlans = visitPlans;
        this.territories = territories;
        this.fleet = fleet;
        this.customers = customers;
        this.solverManager = solverManager;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Starts drawing the territory in the background.
     *
     * @param maxVisitsPerDay the most stores a rep visits in a day
     */
    public TerritoryView start(int maxVisitsPerDay, int timeLimitSeconds, UUID by) {
        if (maxVisitsPerDay < 1 || maxVisitsPerDay > TerritoryPlan.MAX_VISITS_PER_DAY) {
            throw new InvalidSalesRequestException("INVALID_TERRITORY", "A rep visits 1 to %d stores a day"
                    .formatted(TerritoryPlan.MAX_VISITS_PER_DAY));
        }
        if (timeLimitSeconds < TerritoryPlan.MIN_SECONDS || timeLimitSeconds > TerritoryPlan.MAX_SECONDS) {
            throw new InvalidSalesRequestException("INVALID_TERRITORY", "The optimizer runs %d to %d seconds"
                    .formatted(TerritoryPlan.MIN_SECONDS, TerritoryPlan.MAX_SECONDS));
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        UUID planId = Ids.newId();
        // Checked before the shared optimizer: an organization whose own territory is being drawn is told so, not
        // that the optimizer is busy with "another" plan
        transactions.executeWithoutResult(status -> {
            settleStale();
            if (territories.anySolving()) {
                throw new SalesConflictException("TERRITORY_SOLVING", "A territory is already being drawn");
            }
        });
        // The optimizer is shared by every organization: one that is busy says so instead of queueing a plan that
        // would run out its time waiting
        if (!reserveSolver(planId)) {
            throw new SalesConflictException("TERRITORY_SOLVER_BUSY",
                    "The territory optimizer is busy with another plan; try again in a few minutes");
        }
        Problem problem;
        TerritoryPlan plan;
        try {
            problem = transactions.execute(status -> problem(maxVisitsPerDay));
            plan = new TerritoryPlan(planId, Status.SOLVING, maxVisitsPerDay, timeLimitSeconds, null, null, null,
                    by, clock.instant(), null, null);
            transactions.executeWithoutResult(status -> territories.create(plan));
        } catch (RuntimeException e) {
            releaseSolver(planId);
            throw e;
        }
        try {
            solverManager.solveBuilder()
                    .withProblemId(plan.id())
                    .withProblem(problem.solution())
                    .withFinalBestSolutionEventConsumer(event -> finished(organizationId, plan.id(),
                            event.solution()))
                    .withExceptionHandler((id, error) -> failed(organizationId, plan.id(), error))
                    .withConfigOverride(new SolverConfigOverride().withTerminationConfig(
                            TerritorySolverConfig.termination(Duration.ofSeconds(timeLimitSeconds))))
                    .run();
        } catch (RuntimeException e) {
            failed(organizationId, plan.id(), e);
            throw e;
        }
        return view(plan.id());
    }

    /** The plan with every store's proposed rep and days, and how even each rep's days come out. */
    public TerritoryView view(UUID id) {
        return transactions.execute(status -> {
            settleStale();
            TerritoryPlan plan = territories.find(id).orElseThrow(() -> notFound());
            return describe(plan, territories.assignments(id));
        });
    }

    public List<TerritoryPlan> recent() {
        return transactions.execute(status -> {
            settleStale();
            return territories.recent(RECENT);
        });
    }

    /**
     * Gives every store in the plan its rep and days. Stores whose visit plan changed since so that the days no
     * longer fit, or that were removed, are left as they are.
     *
     * @return how many stores were placed
     */
    public int apply(UUID id) {
        return transactions.execute(status -> {
            TerritoryPlan plan = territories.find(id).orElseThrow(() -> notFound());
            if (plan.status() != Status.SOLVED) {
                throw new SalesConflictException("TERRITORY_NOT_SOLVED",
                        "Only a solved territory that was not applied yet can be applied");
            }
            Map<UUID, VisitPlan> current = byLocation(visitPlans.all());
            List<Assignment> fitting = territories.assignments(id).stream()
                    .filter(assignment -> current.containsKey(assignment.locationId())
                            && current.get(assignment.locationId()).fits(assignment.slots()))
                    .toList();
            Instant now = clock.instant();
            visitPlans.place(fitting, now);
            territories.applied(id, now);
            return fitting.size();
        });
    }

    private record Problem(TerritorySolution solution) {
    }

    private Problem problem(int maxVisitsPerDay) {
        List<SalesRep> reps = fleet.salesReps().stream().filter(rep -> !rep.shifts().isEmpty()).toList();
        if (reps.isEmpty()) {
            throw new InvalidSalesRequestException("NO_SALES_REPS",
                    "Add at least one sales rep with working days before drawing the territory");
        }
        List<VisitPlan> plans = visitPlans.all();
        Map<UUID, LocationDetails> locations = customers.activeLocations(
                plans.stream().map(VisitPlan::locationId).toList());
        Map<String, TerritoryRep> repsById = new HashMap<>();
        for (SalesRep rep : reps) {
            boolean home = rep.homeDepot() != null && rep.homeDepot().point() != null;
            repsById.put(rep.id().toString(), new TerritoryRep(rep.id().toString(), rep.shifts().keySet(),
                    home ? rep.homeDepot().point().latitude() : Double.NaN,
                    home ? rep.homeDepot().point().longitude() : Double.NaN));
        }
        List<TerritoryPlace> places = new ArrayList<>();
        List<TerritoryVisit> visits = new ArrayList<>();
        for (VisitPlan plan : plans) {
            LocationDetails location = locations.get(plan.locationId());
            if (location == null || location.point() == null) {
                continue;
            }
            List<TerritoryRep> candidates = repsById.values().stream()
                    .filter(rep -> plan.allowedDays().stream().filter(rep::worksOn).count() >= plan.visitsPerWeek())
                    .sorted(Comparator.comparing(TerritoryRep::id))
                    .toList();
            if (candidates.isEmpty()) {
                candidates = repsById.values().stream().sorted(Comparator.comparing(TerritoryRep::id)).toList();
            }
            TerritoryRep current = plan.repId() == null ? null : repsById.get(plan.repId().toString());
            TerritoryPlace place = new TerritoryPlace(plan.locationId().toString(), location.point().latitude(),
                    location.point().longitude(), plan.visitMinutes(), plan.frequency(), plan.visitsPerWeek(),
                    current == null ? null : current.id(), candidates);
            if (current != null && candidates.contains(current)) {
                place.setRep(current);
            }
            places.add(place);
            List<Slot> allowed = plan.frequency().slots(plan.allowedDays().stream().sorted().toList());
            boolean keepsSlots = current != null && plan.fits(plan.slots());
            for (int i = 0; i < plan.visitsPerWeek(); i++) {
                Slot currentSlot = keepsSlots ? plan.slots().get(i) : null;
                TerritoryVisit visit = new TerritoryVisit(place.getId() + "#" + i, place, allowed, currentSlot);
                if (currentSlot != null && place.getRep() != null) {
                    visit.setSlot(currentSlot);
                }
                visits.add(visit);
            }
        }
        if (places.isEmpty()) {
            throw new InvalidSalesRequestException("NO_VISIT_PLANS",
                    "Add the stores the reps visit, with their location on the map, before drawing the territory");
        }
        TerritorySolution solution = new TerritorySolution(List.copyOf(repsById.values()), places, visits,
                new TerritoryLimits(maxVisitsPerDay));
        // The first territory starts from slices of the map; later ones from what the stores have
        TerritorySeed.sweep(solution);
        return new Problem(solution);
    }

    private void finished(UUID organizationId, UUID id, TerritorySolution solution) {
        releaseSolver(id);
        try {
            Map<String, List<Slot>> slots = solution.getVisits().stream()
                    .filter(visit -> visit.getSlot() != null)
                    .collect(Collectors.groupingBy(visit -> visit.getPlace().getId(),
                            Collectors.mapping(TerritoryVisit::getSlot, Collectors.toList())));
            List<Assignment> assignments = solution.getPlaces().stream()
                    .filter(place -> place.getRep() != null)
                    .map(place -> new Assignment(UUID.fromString(place.getId()), UUID.fromString(place.getRep().id()),
                            slots.getOrDefault(place.getId(), List.of()).stream()
                                    .sorted(Comparator.comparingInt(Slot::index))
                                    .toList()))
                    .toList();
            TenantContext.runAs(organizationId, () -> transactions.executeWithoutResult(status ->
                    territories.solved(id, solution.getScore().hardScore(), solution.getScore().softScore(),
                            assignments, clock.instant())));
        } catch (RuntimeException e) {
            failed(organizationId, id, e);
        }
    }

    private void failed(UUID organizationId, UUID id, Throwable error) {
        releaseSolver(id);
        log.error("Drawing territory {} failed", id, error);
        try {
            TenantContext.runAs(organizationId, () -> transactions.executeWithoutResult(status ->
                    territories.failed(id, "The optimization failed; try again", clock.instant())));
        } catch (RuntimeException e) {
            log.error("Could not mark territory {} as failed", id, e);
        }
    }

    private boolean reserveSolver(UUID planId) {
        synchronized (solving) {
            if (solving.size() >= SOLVER_SLOTS) {
                return false;
            }
            return solving.add(planId);
        }
    }

    private void releaseSolver(UUID planId) {
        synchronized (solving) {
            solving.remove(planId);
        }
    }

    // A plan left solving by a restart would block every later one
    private void settleStale() {
        Instant now = clock.instant();
        territories.recent(RECENT).stream()
                .filter(plan -> plan.status() == Status.SOLVING)
                .filter(plan -> plan.createdAt().plusSeconds(plan.timeLimitSeconds()).plus(STALE_AFTER)
                        .isBefore(now))
                .forEach(plan -> territories.failed(plan.id(), "The optimization was interrupted; try again",
                        now));
    }

    private TerritoryView describe(TerritoryPlan plan, List<Assignment> assignments) {
        Map<UUID, VisitPlan> plans = byLocation(visitPlans.all());
        Map<UUID, String> repNames = fleet.salesReps().stream()
                .collect(Collectors.toMap(SalesRep::id, SalesRep::fullName));
        Map<UUID, LocationDetails> locations = customers.locations(
                assignments.stream().map(Assignment::locationId).toList());
        Map<UUID, int[]> minutes = new HashMap<>();
        Map<UUID, Integer> stores = new HashMap<>();
        List<AssignmentView> rows = new ArrayList<>();
        int moved = 0;
        for (Assignment assignment : assignments) {
            VisitPlan visitPlan = plans.get(assignment.locationId());
            LocationDetails location = locations.get(assignment.locationId());
            if (visitPlan == null) {
                continue;
            }
            int[] days = minutes.computeIfAbsent(assignment.repId(), rep -> new int[28]);
            for (Slot slot : assignment.slots()) {
                visitPlan.frequency().cycleDays(slot).forEach(day -> days[day] += visitPlan.visitMinutes());
            }
            stores.merge(assignment.repId(), 1, Integer::sum);
            boolean repChanged = visitPlan.repId() != null && !visitPlan.repId().equals(assignment.repId());
            boolean daysChanged = !visitPlan.slots().isEmpty()
                    && !visitPlan.slots().stream().map(Slot::index).sorted().toList()
                            .equals(assignment.slots().stream().map(Slot::index).sorted().toList());
            if (repChanged || daysChanged) {
                moved++;
            }
            rows.add(new AssignmentView(assignment.locationId(),
                    location == null ? null : location.customerName(), location == null ? null : location.label(),
                    assignment.repId(), repNames.get(assignment.repId()), visitPlan.frequency(),
                    assignment.slots().stream().map(Slot::index).toList(), visitPlan.repId(), repChanged,
                    daysChanged));
        }
        List<RepLoad> loads = minutes.entrySet().stream()
                .map(entry -> load(entry.getKey(), repNames.get(entry.getKey()), stores.get(entry.getKey()),
                        entry.getValue()))
                .sorted(Comparator.comparing(RepLoad::repName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        rows.sort(Comparator.comparing(AssignmentView::repName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AssignmentView::customerName, Comparator.nullsLast(Comparator.naturalOrder())));
        return new TerritoryView(plan, rows.size(), moved, loads, rows);
    }

    private static RepLoad load(UUID repId, String name, int stores, int[] minutes) {
        int busiest = 0;
        int quietest = Integer.MAX_VALUE;
        int total = 0;
        int working = 0;
        for (int day = 0; day < minutes.length; day++) {
            if (minutes[day] == 0) {
                continue;
            }
            working++;
            total += minutes[day];
            busiest = Math.max(busiest, minutes[day]);
            quietest = Math.min(quietest, minutes[day]);
        }
        return new RepLoad(repId, name, stores, working == 0 ? 0 : Math.round((float) total / working), busiest,
                working == 0 ? 0 : quietest, working);
    }

    private static Map<UUID, VisitPlan> byLocation(List<VisitPlan> plans) {
        return plans.stream().collect(Collectors.toMap(VisitPlan::locationId, Function.identity()));
    }

    private static SalesNotFoundException notFound() {
        return new SalesNotFoundException("TERRITORY_NOT_FOUND", "Territory plan not found");
    }

    /**
     * @param stores the stores with a rep and days in the plan
     * @param moved those that change rep or days against what they have now
     */
    public record TerritoryView(TerritoryPlan plan, int stores, int moved, List<RepLoad> reps,
            List<AssignmentView> assignments) {
    }

    /**
     * How a rep's cycle comes out. Minutes are of visits only, without driving.
     *
     * @param workingDays the days of the cycle with at least one visit
     */
    public record RepLoad(UUID repId, String repName, int stores, int averageMinutes, int busiestMinutes,
            int quietestMinutes, int workingDays) {
    }

    /**
     * @param slots the days of the cycle, 0 to 27: week × 7 + weekday, Monday 0
     * @param currentRepId who visits it now
     */
    public record AssignmentView(UUID locationId, String customerName, String label, UUID repId, String repName,
            VisitFrequency frequency, List<Integer> slots, UUID currentRepId, boolean repChanged,
            boolean daysChanged) {
    }
}
