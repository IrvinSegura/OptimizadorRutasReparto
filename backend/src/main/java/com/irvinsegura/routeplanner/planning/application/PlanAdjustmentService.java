package com.irvinsegura.routeplanner.planning.application;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.planning.application.PlanViews.PlacementOutcome;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioDetail;
import com.irvinsegura.routeplanner.planning.application.PlanViews.StopPlacements;
import com.irvinsegura.routeplanner.planning.application.PlanViews.VehiclePlacements;
import com.irvinsegura.routeplanner.planning.domain.model.InvalidPlanException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanAssembler;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer.Violation;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer.ViolationKind;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer;
import com.irvinsegura.routeplanner.planning.domain.model.PlanNotFoundException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanStateException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemShift;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemVisit;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioSolution;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.VehicleShift;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A person adjusting a draft by hand before publishing it: moving a stop to another vehicle or place, and fixing
 * stops or whole routes so optimizing again keeps them. Every change is scored at once, and where a stop could go is
 * shown with what each place would cost.
 */
@Service
public class PlanAdjustmentService {

    private final ScenarioRepository scenarios;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final SolutionManager<RoutePlan, HardMediumSoftScore> solutionManager;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;

    PlanAdjustmentService(ScenarioRepository scenarios, TravelMatrixProvider travel, TrafficProfiles traffic,
            SolutionManager<RoutePlan, HardMediumSoftScore> solutionManager, PlatformTransactionManager transactions) {
        this.scenarios = scenarios;
        this.travel = travel;
        this.traffic = traffic;
        this.solutionManager = solutionManager;
        this.writes = new TransactionTemplate(transactions);
        this.reads = new TransactionTemplate(transactions);
        this.reads.setReadOnly(true);
    }

    /**
     * @param vehicleId where it goes; null leaves it out of the plan
     * @param position its place among the vehicle's stops, from 0; null for the best one
     * @param pin fix it to the vehicle, so optimizing again keeps it there
     */
    public record MoveStop(UUID vehicleId, Integer position, boolean pin) {
    }

    /**
     * Every place the stop could go, vehicle by vehicle, with the plan as it would be: the best place of each first.
     */
    public StopPlacements placements(UUID scenarioId, String visitId) {
        Draft draft = draft(scenarioId);
        Visit visit = draft.visit(visitId);
        ScenarioSolution now = draft.scored();
        Map<ViolationKind, Integer> brokenNow = countByKind(PlanExplainer.violations(draft.plan));
        VehicleShift from = visit.getShift();
        int fromIndex = from == null ? -1 : from.getVisits().indexOf(visit);
        String pinned = visit.getPinnedShiftId();
        draft.detach(visit);
        // Away from its vehicle the pin would weigh on every other place
        visit.setPinnedShiftId(null);

        List<VehiclePlacements> vehicles = new ArrayList<>();
        for (VehicleShift shift : draft.plan.getShifts()) {
            List<PlacementOutcome> positions = new ArrayList<>();
            for (int index = 0; index <= shift.getVisits().size(); index++) {
                draft.attach(visit, shift, index);
                positions.add(draft.outcome(shift, index, shift == from && index == fromIndex));
                draft.detach(visit);
            }
            PlacementOutcome best = positions.stream().max(BY_SCORE).orElseThrow();
            draft.attach(visit, shift, best.position());
            draft.score();
            List<ViolationKind> newlyBroken = newlyBroken(brokenNow, PlanExplainer.violations(draft.plan));
            draft.detach(visit);
            ProblemShift source = draft.shift(shift.getId());
            vehicles.add(new VehiclePlacements(source.vehicleId(), source.vehicleName(), source.driverName(),
                    shift.isLocked(), best.position(), newlyBroken, positions));
        }
        PlacementOutcome leftOut = draft.outcome(null, -1, from == null);

        // Back as it was, though nothing is saved
        visit.setPinnedShiftId(pinned);
        if (from != null) {
            draft.attach(visit, from, fromIndex);
        }
        vehicles.sort(Comparator.comparing(
                (VehiclePlacements vehicle) -> vehicle.positions().get(vehicle.best()), BY_SCORE).reversed());
        ProblemVisit source = draft.visitSource(visitId);
        return new StopPlacements(visitId, source.customerName(), source.orderRefs(),
                from == null ? null : UUID.fromString(from.getId()), fromIndex, pinned != null, now.hardScore(),
                now.mediumScore(), now.softScore(), now.kpis(), vehicles, leftOut);
    }

    /**
     * Moves a stop to another vehicle or place, or out of the plan, and scores the plan again.
     */
    public ScenarioDetail move(UUID scenarioId, String visitId, MoveStop command) {
        Draft draft = draft(scenarioId);
        Visit visit = draft.visit(visitId);
        draft.detach(visit);
        visit.setPinnedShiftId(null);
        if (command.vehicleId() != null) {
            VehicleShift target = draft.plan.getShifts().stream()
                    .filter(shift -> shift.getId().equals(command.vehicleId().toString()))
                    .findFirst()
                    .orElseThrow(() -> new InvalidPlanException("That vehicle does not go out in this scenario"));
            int position = command.position() == null
                    ? bestPosition(draft, visit, target)
                    : Math.clamp(command.position(), 0, target.getVisits().size());
            draft.attach(visit, target, position);
            if (command.pin()) {
                visit.setPinnedShiftId(target.getId());
            }
        }
        return draft.save();
    }

    /**
     * Fixes a stop to the vehicle it is on, or frees it.
     */
    public ScenarioDetail pinStop(UUID scenarioId, String visitId, boolean pinned) {
        Draft draft = draft(scenarioId);
        Visit visit = draft.visit(visitId);
        if (pinned && visit.getShift() == null) {
            throw new InvalidPlanException("Put the stop on a vehicle before fixing it");
        }
        visit.setPinnedShiftId(pinned ? visit.getShift().getId() : null);
        return draft.save();
    }

    /**
     * Fixes a whole route as it is, or frees it. A fixed route without stops keeps the vehicle out of the plan.
     */
    public ScenarioDetail lockRoute(UUID scenarioId, UUID vehicleId, boolean locked) {
        Draft draft = draft(scenarioId);
        VehicleShift shift = draft.plan.getShifts().stream()
                .filter(candidate -> candidate.getId().equals(vehicleId.toString()))
                .findFirst()
                .orElseThrow(() -> new InvalidPlanException("That vehicle does not go out in this scenario"));
        shift.setLocked(locked);
        return draft.save();
    }

    private int bestPosition(Draft draft, Visit visit, VehicleShift target) {
        PlacementOutcome best = null;
        for (int index = 0; index <= target.getVisits().size(); index++) {
            draft.attach(visit, target, index);
            PlacementOutcome outcome = draft.outcome(target, index, false);
            if (best == null || BY_SCORE.compare(outcome, best) > 0) {
                best = outcome;
            }
            draft.detach(visit);
        }
        return best == null ? 0 : best.position();
    }

    private static final Comparator<PlacementOutcome> BY_SCORE = Comparator
            .comparingLong(PlacementOutcome::hardScore)
            .thenComparingLong(PlacementOutcome::mediumScore)
            .thenComparingLong(PlacementOutcome::softScore);

    private static Map<ViolationKind, Integer> countByKind(List<Violation> violations) {
        Map<ViolationKind, Integer> counts = new EnumMap<>(ViolationKind.class);
        violations.forEach(violation -> counts.merge(violation.kind(), 1, Integer::sum));
        return counts;
    }

    // The rules broken more often than before: what this place would add
    private static List<ViolationKind> newlyBroken(Map<ViolationKind, Integer> before, List<Violation> after) {
        return countByKind(after).entrySet().stream()
                .filter(entry -> entry.getValue() > before.getOrDefault(entry.getKey(), 0))
                .map(Map.Entry::getKey)
                .toList();
    }

    private Draft draft(UUID scenarioId) {
        PlanningScenario scenario = read(() -> scenarios.findById(scenarioId).orElseThrow(PlanNotFoundException::new));
        if (scenario.status() != ScenarioStatus.DRAFT) {
            throw new PlanStateException("Only a draft can be adjusted; this one is " + scenario.status());
        }
        if (scenario.solution() == null) {
            throw new PlanStateException("Optimize the scenario before adjusting it");
        }
        ScenarioProblem problem = scenario.problem();
        RoutePlan plan = PlanAssembler.toRoutePlan(problem, ScenarioTravel.of(travel, traffic, problem, scenario.serviceDate()),
                scenario.weightProfile(), scenario.solution());
        return new Draft(scenario, plan);
    }

    private <T> T read(Supplier<T> action) {
        return reads.execute(status -> action.get());
    }

    /**
     * A draft laid out as the solver sees it, to change and score.
     */
    private final class Draft {

        private final PlanningScenario scenario;
        private final RoutePlan plan;

        Draft(PlanningScenario scenario, RoutePlan plan) {
            this.scenario = scenario;
            this.plan = plan;
        }

        Visit visit(String visitId) {
            return plan.getVisits().stream()
                    .filter(visit -> visit.getId().equals(visitId))
                    .findFirst()
                    .orElseThrow(() -> new InvalidPlanException("That stop is not in this scenario"));
        }

        ProblemVisit visitSource(String visitId) {
            return scenario.problem().visits().stream()
                    .filter(visit -> visit.id().equals(visitId))
                    .findFirst()
                    .orElseThrow();
        }

        ProblemShift shift(String shiftId) {
            return scenario.problem().shifts().stream()
                    .filter(shift -> shift.vehicleId().toString().equals(shiftId))
                    .findFirst()
                    .orElseThrow();
        }

        void detach(Visit visit) {
            if (visit.getShift() != null) {
                visit.getShift().getVisits().remove(visit);
                visit.setShift(null);
            }
        }

        void attach(Visit visit, VehicleShift shift, int index) {
            shift.getVisits().add(index, visit);
            visit.setShift(shift);
        }

        void score() {
            solutionManager.update(plan);
        }

        ScenarioSolution scored() {
            score();
            return PlanAssembler.toSolution(plan, scenario.problem(), scenario.solution().finished());
        }

        /**
         * The plan scored with the stop where it is now.
         *
         * @param shift the vehicle it is on; null when left out
         */
        PlacementOutcome outcome(VehicleShift shift, int position, boolean current) {
            ScenarioSolution solution = scored();
            String after = shift != null && position > 0
                    ? visitSource(shift.getVisits().get(position - 1).getId()).customerName()
                    : null;
            return new PlacementOutcome(position, after, current, solution.hardScore(), solution.mediumScore(),
                    solution.softScore(), solution.kpis().costCents(), solution.kpis().distanceMeters(),
                    solution.kpis().workSeconds(), solution.kpis().lateStops());
        }

        ScenarioDetail save() {
            PlanningScenario adjusted = scenario.adjusted(scored());
            writes.executeWithoutResult(status -> {
                if (!scenarios.update(adjusted)) {
                    throw new PlanStateException("The scenario changed meanwhile; reload it and try again");
                }
            });
            return read(() -> ScenarioDetail.of(scenarios.findById(scenario.id()).orElseThrow()));
        }
    }
}
