package com.irvinsegura.routeplanner.planning.domain.solver;

import static org.assertj.core.api.Assertions.assertThat;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The whole solver on a small day in Monterrey: everything that fits gets a route without breaking a hard rule.
 */
class RoutingSolverTest {

    private static final long EIGHT = 8 * 3600;

    @Test
    void aSmallDayIsSolvedWithoutBreakingHardRules() {
        Random random = new Random(42);
        GeoPoint depot = new GeoPoint(25.7781, -100.1880);
        List<GeoPoint> places = new ArrayList<>(List.of(depot));
        for (int i = 0; i < 40; i++) {
            places.add(new GeoPoint(25.62 + random.nextDouble() * 0.16, -100.40 + random.nextDouble() * 0.20));
        }
        TravelTimes travel = straightLines(places);
        List<Visit> visits = new ArrayList<>();
        for (int i = 1; i < places.size(); i++) {
            // Mornings for half the stores, afternoons for the rest
            long opens = i % 2 == 0 ? EIGHT + 3600 : EIGHT + 5 * 3600;
            visits.add(new Visit("v" + i, i, new long[] {40_000 + random.nextInt(60_000), 2 + random.nextInt(10)},
                    new long[] {0, 0}, new long[][] {{opens, opens + 3 * 3600}}, 600, Visit.Priority.NORMAL,
                    i % 10 == 0 ? Set.of(VehicleSkill.REFRIGERATED) : Set.of(), 600));
        }
        List<VehicleShift> shifts = List.of(
                new VehicleShift("cold", 0, 0, EIGHT, EIGHT + 10 * 3600, 10 * 3600, new long[] {1_500_000, 120},
                        Set.of(VehicleSkill.REFRIGERATED), 40_000, 900, 15_000, travel),
                new VehicleShift("van", 0, 0, EIGHT, EIGHT + 10 * 3600, 10 * 3600, new long[] {1_500_000, 120},
                        Set.of(), 30_000, 700, 15_000, travel),
                new VehicleShift("truck", 0, 0, EIGHT, EIGHT + 10 * 3600, 10 * 3600, new long[] {3_500_000, 300},
                        Set.of(), 60_000, 1_200, 15_000, travel));
        RoutePlan problem = new RoutePlan(travel, shifts, visits, ConstraintWeightOverrides.none());

        RoutePlan solved = SolverFactory.<RoutePlan>create(
                        RoutingSolverConfig.create(Duration.ofSeconds(5), Duration.ofSeconds(2)))
                .buildSolver()
                .solve(problem);

        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().mediumScore()).isZero();
        assertThat(solved.getVisits()).allSatisfy(visit -> assertThat(visit.getShift()).isNotNull());
        // Cold stops only ride the refrigerated vehicle
        assertThat(solved.getVisits()).filteredOn(visit -> !visit.getRequiredSkills().isEmpty())
                .allSatisfy(visit -> assertThat(visit.getShift().getId()).isEqualTo("cold"));
    }

    // 28 km/h with a 1.3 detour factor, like the straight-line routing engine
    static TravelTimes straightLines(List<GeoPoint> places) {
        int n = places.size();
        long[][] seconds = new long[n][n];
        long[][] meters = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                long distance = Math.round(places.get(i).distanceMetersTo(places.get(j)) * 1.3);
                meters[i][j] = distance;
                seconds[i][j] = Math.round(distance / (28_000.0 / 3600));
            }
        }
        return new TravelTimes(seconds, meters);
    }
}
