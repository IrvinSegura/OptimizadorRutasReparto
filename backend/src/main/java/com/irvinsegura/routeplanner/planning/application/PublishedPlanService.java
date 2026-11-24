package com.irvinsegura.routeplanner.planning.application;

import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.planning.domain.model.PlannedRoute;
import com.irvinsegura.routeplanner.planning.domain.model.PlannedStop;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemDepot;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemShift;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemVisit;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads a published plan from the scenario's snapshot, so the routes come out exactly as the dispatcher saw them.
 */
@Service
class PublishedPlanService implements PublishedPlans {

    // Plans of a few days of every organization; past it the cache starts over
    private static final int MAX_CACHED_LIMITS = 2_000;

    private final ScenarioRepository scenarios;
    private final Map<UUID, CachedLimits> limitsCache = new ConcurrentHashMap<>();

    PublishedPlanService(ScenarioRepository scenarios) {
        this.scenarios = scenarios;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PublishedPlan> published(UUID scenarioId) {
        return scenarios.findById(scenarioId)
                .filter(scenario -> scenario.status() == ScenarioStatus.PUBLISHED && scenario.solution() != null)
                .map(PublishedPlanService::toPlan);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlanLimits> limits(UUID scenarioId) {
        // Every driver action asks for them; reading the version is one indexed row instead of the whole scenario
        Optional<Long> version = scenarios.versionOf(scenarioId);
        if (version.isEmpty()) {
            return Optional.empty();
        }
        CachedLimits cached = limitsCache.get(scenarioId);
        if (cached != null && cached.version() == version.get()) {
            return cached.limits();
        }
        Optional<PlanLimits> limits = readLimits(scenarioId);
        if (limitsCache.size() >= MAX_CACHED_LIMITS) {
            limitsCache.clear();
        }
        limitsCache.put(scenarioId, new CachedLimits(version.get(), limits));
        return limits;
    }

    private record CachedLimits(long version, Optional<PlanLimits> limits) {
    }

    private Optional<PlanLimits> readLimits(UUID scenarioId) {
        return scenarios.findById(scenarioId).map(scenario -> {
            ScenarioProblem problem = scenario.problem();
            Map<UUID, ShiftLimits> shifts = new HashMap<>();
            for (ProblemShift shift : problem.shifts()) {
                shifts.putIfAbsent(shift.vehicleId(), new ShiftLimits(shift.capacity(),
                        shift.ends().toSecondOfDay(), shift.maxWorkMinutes(),
                        shift.skills().stream().map(Enum::name).collect(Collectors.toSet()), shift.vehicleType(),
                        shift.co2GramsPerKm()));
            }
            return new PlanLimits(problem.dimensions(),
                    scenario.weightProfile().toleranceMinutes(problem.windowToleranceMinutes()), shifts);
        });
    }

    private static PublishedPlan toPlan(PlanningScenario scenario) {
        ScenarioProblem problem = scenario.problem();
        Map<UUID, ProblemShift> shifts = problem.shifts().stream()
                .collect(Collectors.toMap(ProblemShift::vehicleId, Function.identity(), (first, second) -> first));
        Map<UUID, ProblemDepot> depots = problem.depots().stream()
                .collect(Collectors.toMap(ProblemDepot::id, Function.identity()));
        Map<String, ProblemVisit> visits = problem.visits().stream()
                .collect(Collectors.toMap(ProblemVisit::id, Function.identity()));
        List<PublishedRoute> routes = new ArrayList<>();
        for (PlannedRoute route : scenario.solution().routes()) {
            if (route.stops().isEmpty()) {
                continue;
            }
            ProblemShift shift = shifts.get(route.vehicleId());
            ProblemDepot depot = depots.get(shift.depotId());
            ProblemDepot end = shift.returnDepotId() == null ? null : depots.get(shift.returnDepotId());
            List<PublishedStop> stops = new ArrayList<>();
            int sequence = 1;
            for (PlannedStop stop : route.stops()) {
                ProblemVisit visit = visits.get(stop.visitId());
                stops.add(new PublishedStop(sequence++, visit.orderIds(), visit.orderRefs(), visit.locationId(),
                        visit.customerCode(), visit.customerName(), visit.address(), visit.latitude(),
                        visit.longitude(), visit.windows(), visit.serviceSeconds(), visit.delivery(), visit.pickup(),
                        visit.phone(), visit.accessNotes(), visit.amountDueCents(), visit.notes(), stop.arrivesAt(),
                        stop.departsAt()));
            }
            routes.add(new PublishedRoute(route.vehicleId(), shift.vehicleName(), shift.plate(), shift.driverId(),
                    shift.driverName(), depot.id(), depot.name(), depot.latitude(), depot.longitude(),
                    end == null ? null : new PublishedDepot(end.id(), end.name(), end.latitude(), end.longitude()),
                    route.leavesAt(), route.returnsAt(), route.distanceMeters(), stops));
        }
        return new PublishedPlan(scenario.id(), scenario.serviceDate(), scenario.publishedAt(), problem.dimensions(),
                routes);
    }
}
