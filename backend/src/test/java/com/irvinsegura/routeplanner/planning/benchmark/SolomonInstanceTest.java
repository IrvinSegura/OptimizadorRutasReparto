package com.irvinsegura.routeplanner.planning.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.planning.benchmark.SolomonInstance.Measure;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingSolverConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * The benchmark's reader and mapping on a tiny instance whose best plan is known by hand.
 */
class SolomonInstanceTest {

    // Two customers east of the depot fill one vehicle; the one west needs a second vehicle
    private static final String TINY = """
            TINY1

            VEHICLE
            NUMBER     CAPACITY
              3          60

            CUSTOMER
            CUST NO.  XCOORD.   YCOORD.    DEMAND   READY TIME  DUE DATE   SERVICE   TIME

                0      50         50          0          0        200          0
                1      60         50         30          0        100         10
                2      70         50         30          0        100         10
                3      30         50         30          0         25         10
            """;

    @Test
    void readsTheVehiclesAndTheDepotFirst() {
        SolomonInstance instance = SolomonInstance.parse(TINY);

        assertThat(instance.name()).isEqualTo("TINY1");
        assertThat(instance.vehicles()).isEqualTo(3);
        assertThat(instance.capacity()).isEqualTo(60);
        assertThat(instance.customers()).hasSize(4);
        assertThat(instance.depot().due()).isEqualTo(200);
        assertThat(instance.customers().get(3).due()).isEqualTo(25);
    }

    @Test
    void thePlannerFindsTheBestPlanAndItIsMeasuredInSolomonUnits() {
        SolomonInstance instance = SolomonInstance.parse(TINY);
        RoutePlan solved = SolverFactory.<RoutePlan>create(
                        RoutingSolverConfig.create(Duration.ofSeconds(2), Duration.ofSeconds(1)))
                .buildSolver()
                .solve(instance.toRoutePlan());

        Measure measure = instance.measure(solved);

        assertThat(measure.feasible()).isTrue();
        assertThat(measure.vehicles()).isEqualTo(2);
        // East and back (20 + 20) plus west and back (20 + 20)
        assertThat(measure.distance()).isCloseTo(80, within(1e-9));
    }
}
