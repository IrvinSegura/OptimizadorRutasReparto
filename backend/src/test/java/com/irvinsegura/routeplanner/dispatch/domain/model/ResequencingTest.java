package com.irvinsegura.routeplanner.dispatch.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Travel;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Resequencing.Proposal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Places on a straight road: point i is i kilometers from the depot (point 0), a minute per kilometer. The vehicle
 * goes on from the depot at 08:00.
 */
class ResequencingTest {

    private static final long HOUR = 3600;
    private static final long EIGHT = 8 * HOUR;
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
    void stopsZigzaggingUpAndDownTheRoadGoInOneSweep() {
        Visit far = stop(1, 9, ANY_TIME);
        Visit near = stop(2, 2, ANY_TIME);
        Visit middle = stop(3, 5, ANY_TIME);
        RouteState route = route(List.of(far, near, middle));

        Proposal proposal = Resequencing.propose(route, ROAD, Map.of());

        // Any order that never doubles back is as short: the near stop first, then out to the far end and back
        assertThat(proposal.proposed().order().getFirst()).isEqualTo(near);
        assertThat(proposal.changesOrder()).isTrue();
        // 9 + 7 + 3 + 5 km now; 9 there and 9 back once it stops zigzagging
        assertThat(proposal.current().meters()).isEqualTo(24_000);
        assertThat(proposal.proposed().meters()).isEqualTo(18_000);
        assertThat(proposal.proposed().beats(proposal.current())).isTrue();
    }

    @Test
    void aStoreClosingEarlyGoesFirstEvenIfItDrivesMore() {
        Visit near = stop(1, 2, ANY_TIME);
        // Receives until 08:12: going there after the near one gets there at 08:15
        Visit closing = stop(2, 10, new long[][] {{EIGHT, EIGHT + 12 * 60}});
        RouteState route = route(List.of(near, closing));

        Proposal proposal = Resequencing.propose(route, ROAD, Map.of());

        assertThat(proposal.current().lateStops()).isEqualTo(1);
        assertThat(proposal.proposed().order()).containsExactly(closing, near);
        assertThat(proposal.proposed().problems()).isZero();
    }

    @Test
    void aStopIsNotReachedWhileItsZoneIsClosedToTheVehicle() {
        Visit downtown = stop(1, 2, ANY_TIME);
        Visit outskirts = stop(2, 6, ANY_TIME);
        RouteState route = route(List.of(downtown, outskirts));
        // Downtown is closed to this truck until 08:10
        Map<UUID, long[][]> closed = Map.of(downtown.stopId(), new long[][] {{0, EIGHT + 600}});

        Proposal proposal = Resequencing.propose(route, ROAD, closed);

        assertThat(proposal.current().zoneStops()).isEqualTo(1);
        assertThat(proposal.proposed().order()).containsExactly(outskirts, downtown);
        assertThat(proposal.proposed().zoneStops()).isZero();
    }

    @Test
    void anOrderAlreadyAtItsBestStaysAsItIs() {
        Visit first = stop(1, 3, ANY_TIME);
        Visit second = stop(2, 7, ANY_TIME);
        RouteState route = route(List.of(first, second));

        Proposal proposal = Resequencing.propose(route, ROAD, Map.of());

        assertThat(proposal.changesOrder()).isFalse();
        assertThat(proposal.proposed().beats(proposal.current())).isFalse();
        assertThat(proposal.worthApplying()).isFalse();
    }

    @Test
    void aGainTooSmallToNoticeIsNotWorthANewOrder() {
        Visit a = stop(1, 3, ANY_TIME);
        Visit b = stop(2, 7, ANY_TIME);
        // One stop 10 min late, back at 12:00, 20 km
        Resequencing.Outcome current = outcome(List.of(a, b), 1, 600, 12 * HOUR, 20_000);

        // Same rules, 30 s less late but back 20 min later: the seconds do not pay for it
        assertThat(worth(current, outcome(List.of(b, a), 1, 570, 12 * HOUR + 1200, 20_000))).isFalse();
        // 50 m less is a tie too
        assertThat(worth(current, outcome(List.of(b, a), 1, 600, 12 * HOUR, 19_950))).isFalse();
        // A minute less late is worth it even if it drives more
        assertThat(worth(current, outcome(List.of(b, a), 1, 540, 12 * HOUR, 25_000))).isTrue();
        // One rule less broken always is
        assertThat(worth(current, outcome(List.of(b, a), 0, 0, 13 * HOUR, 29_000))).isTrue();
        // Back two minutes sooner, too
        assertThat(worth(current, outcome(List.of(b, a), 1, 600, 12 * HOUR - 120, 20_000))).isTrue();
        // But never the same order
        assertThat(worth(current, outcome(List.of(a, b), 0, 0, 11 * HOUR, 10_000))).isFalse();
    }

    @Test
    void aClosedSpanIsReadOnTheClock() {
        long[][] night = {{22 * HOUR, 24 * HOUR}, {0, 6 * HOUR}};
        assertThat(Resequencing.closedAt(night, 23 * HOUR)).isTrue();
        assertThat(Resequencing.closedAt(night, 5 * HOUR)).isTrue();
        assertThat(Resequencing.closedAt(night, 6 * HOUR)).isFalse();
        assertThat(Resequencing.closedAt(null, 5 * HOUR)).isFalse();
    }

    private static boolean worth(Resequencing.Outcome current, Resequencing.Outcome proposed) {
        return new Proposal(current, proposed).worthApplying();
    }

    private static Resequencing.Outcome outcome(List<Visit> order, int problems, long lateSeconds, long returnsAt,
            long meters) {
        return new Resequencing.Outcome(order, problems, problems, 0, lateSeconds, returnsAt, meters, false, false,
                List.of());
    }

    private static Visit stop(int sequence, int point, long[][] windows) {
        return new Visit(UUID.randomUUID(), sequence, point, windows, 300, new long[] {1}, new long[] {0});
    }

    private static RouteState route(List<Visit> ahead) {
        return new RouteState(0, 0, EIGHT, EIGHT, ahead, ahead, ahead.size(), null, null, null, 0);
    }
}
