package com.irvinsegura.routeplanner.dispatch.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Travel;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution.Blocker;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution.Result;
import com.irvinsegura.routeplanner.dispatch.domain.model.Redistribution.Target;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Places on a straight road: point i is at kilometer i, a minute per kilometer. The depot is at kilometer 10; one
 * truck works east of it, the other west. Routes go on at 08:00.
 */
class RedistributionTest {

    private static final long HOUR = 3600;
    private static final long EIGHT = 8 * HOUR;
    private static final long[][] ANY_TIME = {};
    private static final int DEPOT = 10;

    private static final Travel ROAD = new Travel() {
        @Override
        public long seconds(int from, int to) {
            return Math.abs(from - to) * 60L;
        }

        @Override
        public long meters(int from, int to) {
            return Math.abs(from - to) * 1000L;
        }
    };

    @Test
    void eachStopGoesToTheRouteWorkingNearIt() {
        RouteState east = route(null, DEPOT, stop(12, ANY_TIME), stop(13, ANY_TIME));
        RouteState west = route(null, DEPOT, stop(1, ANY_TIME), stop(0, ANY_TIME));
        Visit farEast = stop(14, ANY_TIME);
        Visit onTheWayWest = stop(2, ANY_TIME);

        Result result = Redistribution.distribute(List.of(target(east), target(west)),
                List.of(farEast, onTheWayWest), ROAD);

        assertThat(result.receivedBy()).containsEntry(farEast.stopId(), 0).containsEntry(onTheWayWest.stopId(), 1);
        assertThat(result.left()).isEmpty();
        // Each lands where it adds least, ties to the earliest place: on the east run, on the way out west
        assertThat(result.orders().get(0)).hasSize(3).contains(farEast);
        assertThat(result.orders().get(1).getFirst()).isEqualTo(onTheWayWest);
    }

    @Test
    void aFullTruckPassesTheStopToTheNextBest() {
        // The east truck carries 2 boxes and has room for 2
        RouteState east = route(new long[] {2}, DEPOT, stop(12, ANY_TIME), stop(13, ANY_TIME));
        RouteState west = route(null, DEPOT, stop(0, ANY_TIME));
        Visit farEast = stop(14, ANY_TIME);

        Result result = Redistribution.distribute(List.of(target(east), target(west)), List.of(farEast), ROAD);

        assertThat(result.receivedBy()).containsEntry(farEast.stopId(), 1);
    }

    @Test
    void aStopNeedingWhatTheNearTruckLacksGoesFarther() {
        RouteState east = route(null, DEPOT, stop(12, ANY_TIME));
        RouteState west = route(null, DEPOT, stop(0, ANY_TIME));
        Visit farEast = stop(14, ANY_TIME);

        Result result = Redistribution.distribute(
                List.of(new Target(east, Map.of(farEast.stopId(), false)), target(west)), List.of(farEast), ROAD);

        assertThat(result.receivedBy()).containsEntry(farEast.stopId(), 1);
    }

    @Test
    void aStopThatWouldArriveLateEverywhereStaysForTheDispatcher() {
        RouteState east = route(null, DEPOT, stop(12, ANY_TIME));
        // Receives only until 08:05 and is 30 km from the depot
        Visit closing = stop(40, new long[][] {{EIGHT, EIGHT + 5 * 60}});
        Visit fine = stop(15, ANY_TIME);

        Result result = Redistribution.distribute(List.of(target(east)), List.of(closing, fine), ROAD);

        assertThat(result.left()).containsExactly(Map.entry(closing.stopId(), Blocker.LATE));
        assertThat(result.receivedBy()).containsOnlyKeys(fine.stopId());
        assertThat(Redistribution.distribute(List.of(), List.of(fine), ROAD).left())
                .containsEntry(fine.stopId(), Blocker.NO_ROUTES);
    }

    @Test
    void theStopWithOneGoodRouteChoosesFirst() {
        // Room for one more box on the east truck; the west one is already out at kilometer 0 with room to spare
        RouteState east = route(new long[] {2}, DEPOT, stop(12, ANY_TIME));
        RouteState west = route(null, 0, stop(1, ANY_TIME));
        // Must be served by 08:06: only the east truck, at the depot, gets there in time
        Visit urgent = stop(15, new long[][] {{EIGHT, EIGHT + 6 * 60}});
        // Fits on both, and is cheaper on the east truck
        Visit easy = stop(13, ANY_TIME);

        Result result = Redistribution.distribute(List.of(target(east), target(west)), List.of(easy, urgent), ROAD);

        assertThat(result.receivedBy()).containsEntry(urgent.stopId(), 0).containsEntry(easy.stopId(), 1);
        assertThat(result.left()).isEmpty();
    }

    private static Target target(RouteState state) {
        return new Target(state, Map.of());
    }

    private static RouteState route(long[] capacity, int from, Visit... ahead) {
        List<Visit> visits = List.of(ahead);
        return new RouteState(DEPOT, from, EIGHT, EIGHT, visits, visits, visits.size(), capacity, null, null, 0);
    }

    // One box each
    private static Visit stop(int point, long[][] windows) {
        return new Visit(UUID.randomUUID(), 0, point, windows, 0, new long[] {1}, new long[] {0});
    }
}
