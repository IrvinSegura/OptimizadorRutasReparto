package com.irvinsegura.routeplanner.dispatch.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Placement;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Travel;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Places on a straight road: point i is i kilometers from the depot (point 0), a minute per kilometer.
 */
class InsertionTest {

    private static final long HOUR = 3600;
    private static final long[][] ANY_TIME = {};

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
    void theNewStopGoesWhereItAddsTheLeastTime() {
        Visit near = stop(1, 2);
        Visit far = stop(2, 8);
        RouteState route = route(List.of(near, far), null, null);

        List<Placement> placements = Insertion.placements(route, added(5, ANY_TIME), ROAD);

        Placement best = placements.getFirst();
        assertThat(best.index()).isEqualTo(1);
        assertThat(best.sequence()).isEqualTo(2);
        // On the way from km 2 to km 8: no kilometer and only its service time added
        assertThat(best.addedMeters()).isZero();
        assertThat(best.addedSeconds()).isEqualTo(600);
        assertThat(best.arrivesAt()).isEqualTo(8 * HOUR + 2 * 60 + 300 + 3 * 60);
        assertThat(best.problems()).isZero();
        assertThat(placements).hasSize(3);
        assertThat(best.timings()).extracting(Insertion.Timing::stopId)
                .containsExactly(near.stopId(), null, far.stopId());
    }

    @Test
    void aPlaceThatKeepsEveryoneOnTimeBeatsAShorterOne() {
        // The far stop closes at 08:10: going to km 5 first makes it late
        Visit tight = new Visit(UUID.randomUUID(), 1, 8, new long[][] {{8 * HOUR, 8 * HOUR + 600}}, 300,
                new long[] {1}, new long[] {0});
        RouteState route = route(List.of(tight), null, null);

        Placement best = Insertion.placements(route, added(5, ANY_TIME), ROAD).getFirst();

        assertThat(best.index()).isEqualTo(1);
        assertThat(best.madeLate()).isZero();
        assertThat(best.newLate()).isZero();
    }

    @Test
    void capacityAndShiftAreReported() {
        RouteState route = route(List.of(stop(1, 2)), new long[] {1}, 8 * HOUR + 600);

        Placement best = Insertion.placements(route, added(30, ANY_TIME), ROAD).getFirst();

        // One loaded plus one more over a capacity of one; back at 09:15 against a shift ending at 08:10
        assertThat(best.overCapacity()).isTrue();
        assertThat(best.peakLoad()).containsExactly(2);
        assertThat(best.overShiftSeconds()).isPositive();
        assertThat(best.problems()).isEqualTo(2);
    }

    @Test
    void serviceWaitsForTheWindowToOpen() {
        assertThat(Insertion.serviceStart(100, new long[][] {{200, 300}})).isEqualTo(200);
        assertThat(Insertion.serviceStart(250, new long[][] {{200, 300}})).isEqualTo(250);
        assertThat(Insertion.serviceStart(400, new long[][] {{200, 300}, {500, 600}})).isEqualTo(500);
        assertThat(Insertion.serviceStart(700, new long[][] {{200, 300}})).isEqualTo(700);
    }

    private static Visit stop(int sequence, int point) {
        return new Visit(UUID.randomUUID(), sequence, point, ANY_TIME, 300, new long[] {1}, new long[] {0});
    }

    private static Visit added(int point, long[][] windows) {
        return new Visit(null, 0, point, windows, 600, new long[] {1}, new long[] {0});
    }

    private static RouteState route(List<Visit> ahead, long[] capacity, Long endsAt) {
        long start = 8 * HOUR;
        return new RouteState(0, 0, start, start, ahead, ahead, ahead.size(), capacity, endsAt, null, 0);
    }
}
