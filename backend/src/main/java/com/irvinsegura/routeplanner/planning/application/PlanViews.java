package com.irvinsegura.routeplanner.planning.application;

import com.irvinsegura.routeplanner.planning.domain.model.Kpis;
import com.irvinsegura.routeplanner.planning.domain.model.PlanExplainer.ViolationKind;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ProblemVisit;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioSolution;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the panel shows of scenarios.
 */
public final class PlanViews {

    private PlanViews() {
    }

    /**
     * A scenario without its snapshot or routes, for lists.
     *
     * @param score null until optimized
     * @param finished false while the optimizer is still improving the plan
     */
    public record ScenarioSummary(
            UUID id,
            LocalDate serviceDate,
            UUID depotId,
            String name,
            ScenarioStatus status,
            WeightProfile weightProfile,
            int timeLimitSeconds,
            int stops,
            int orders,
            int vehicles,
            int skippedOrders,
            String score,
            boolean feasible,
            boolean finished,
            Kpis kpis,
            Instant publishedAt,
            UUID publishedBy,
            int version,
            Instant createdAt) {

        static ScenarioSummary of(PlanningScenario scenario) {
            ScenarioProblem problem = scenario.problem();
            ScenarioSolution solution = scenario.solution();
            return new ScenarioSummary(scenario.id(), scenario.serviceDate(), scenario.depotId(), scenario.name(),
                    scenario.status(), scenario.weightProfile(), scenario.timeLimitSeconds(), problem.visits().size(),
                    problem.visits().stream().mapToInt(visit -> visit.orderIds().size()).sum()
                            + problem.skipped().size(),
                    problem.shifts().size(), problem.skipped().size(),
                    solution == null ? null : solution.score(),
                    solution != null && solution.hardScore() >= 0,
                    solution != null && solution.finished(),
                    solution == null ? null : solution.kpis(),
                    scenario.publishedAt(), scenario.publishedBy(), scenario.version(), scenario.createdAt());
        }
    }

    /**
     * A scenario with what it plans and the best plan found. Times in the plan are seconds since local midnight.
     */
    /**
     * Where a stop could go, with the plan as it is now to compare against.
     *
     * @param vehicleId the vehicle it is on; null when left out
     * @param position its place among that vehicle's stops, from 0; -1 when left out
     * @param vehicles each vehicle with every place on it, the vehicle with the best place first
     * @param leftOut the plan without the stop
     */
    public record StopPlacements(
            String visitId,
            String customerName,
            List<String> orderRefs,
            UUID vehicleId,
            int position,
            boolean pinned,
            long hardScore,
            long mediumScore,
            long softScore,
            Kpis kpis,
            List<VehiclePlacements> vehicles,
            PlacementOutcome leftOut) {
    }

    /**
     * @param best the index in {@code positions} of the place that leaves the best plan
     * @param newlyBroken the hard rules the plan would break, or break more often, with the stop at its best place
     */
    public record VehiclePlacements(
            UUID vehicleId,
            String vehicleName,
            String driverName,
            boolean locked,
            int best,
            List<ViolationKind> newlyBroken,
            List<PlacementOutcome> positions) {
    }

    /**
     * The whole plan with the stop at one place.
     *
     * @param position its place among the vehicle's stops, from 0; -1 for left out
     * @param afterCustomer the stop it would follow; null for the first one
     * @param current where it is now
     */
    public record PlacementOutcome(
            int position,
            String afterCustomer,
            boolean current,
            long hardScore,
            long mediumScore,
            long softScore,
            long costCents,
            long distanceMeters,
            long workSeconds,
            int lateStops) {
    }

    public record ScenarioDetail(ScenarioSummary summary, ScenarioProblem problem, ScenarioSolution solution) {

        static ScenarioDetail of(PlanningScenario scenario) {
            return new ScenarioDetail(ScenarioSummary.of(scenario), scenario.problem(), scenario.solution());
        }
    }

    /**
     * How the day's orders moved since a scenario's snapshot.
     *
     * @param newOrders pending orders of the day the scenario does not have
     * @param newOrderRefs the references of the first of them
     * @param removedOrders orders of a draft's snapshot that are no longer to plan; 0 for other states
     * @param routesStarted a driver started a route of this published plan: a newer plan replaces only its routes
     *        still in the depot
     */
    public record ScenarioChanges(int newOrders, List<String> newOrderRefs, int removedOrders,
            boolean routesStarted) {

        public static final int MAX_REFS = 10;

        public ScenarioChanges {
            newOrderRefs = List.copyOf(newOrderRefs);
        }
    }

    /**
     * The line a vehicle follows on the map, from its depot through its stops and back.
     */
    public record RouteGeometry(UUID vehicleId, List<GeoPoint> points) {

        public RouteGeometry {
            points = List.copyOf(points);
        }
    }

    /**
     * News about an optimization, for whoever watches the scenario.
     *
     * @param status SOLVING while it runs, DRAFT once it stopped
     * @param error why it failed; null otherwise
     */
    public record PlanProgress(
            UUID organizationId,
            UUID scenarioId,
            ScenarioStatus status,
            String score,
            boolean feasible,
            boolean finished,
            Kpis kpis,
            String error) {

        static PlanProgress of(UUID organizationId, UUID scenarioId, ScenarioStatus status,
                ScenarioSolution solution, String error) {
            return new PlanProgress(organizationId, scenarioId, status, solution == null ? null : solution.score(),
                    solution != null && solution.hardScore() >= 0, status != ScenarioStatus.SOLVING,
                    solution == null ? null : solution.kpis(), error);
        }
    }

    static GeoPoint pointOf(ProblemVisit visit) {
        return new GeoPoint(visit.latitude(), visit.longitude());
    }
}
