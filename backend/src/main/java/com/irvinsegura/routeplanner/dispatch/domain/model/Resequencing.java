package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Replay;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Travel;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A better order for the stops still ahead on a route, from where the vehicle is now and at the current time. Stops
 * already visited and the one the driver is at stay where they are; the vehicle and its load do not change, so only
 * the order does. Times are seconds since local midnight of the service date, as in {@link Insertion}.
 *
 * <p>Orders are compared by the rules they break first (stops late, stops reached while their zone is closed to the
 * vehicle, back after the shift, workday too long), then by minutes late, then by when the vehicle is back, then by
 * kilometers. The search starts from the current order and from two quick guesses and improves each by moving one
 * to three stops at a time and by reversing stretches, until nothing improves.
 */
public final class Resequencing {

    /** Past this many stops the search stops early; the result is still never worse than the current order. */
    private static final int MAX_ROUNDS = 200;

    /** Less than this many seconds late or sooner back is not worth bothering the driver with a new order. */
    static final long NOTICEABLE_SECONDS = 60;

    /** Nor is driving less than this many meters less. */
    static final long NOTICEABLE_METERS = 100;

    private Resequencing() {
    }

    /**
     * How an order of the stops ahead plays out.
     *
     * @param problems rules broken: stops late, stops in a closed zone, back after the shift, workday too long
     * @param timings when each stop is reached and left, in this order
     */
    public record Outcome(List<Visit> order, int problems, int lateStops, int zoneStops, long lateSeconds,
            long returnsAt, long meters, boolean overShift, boolean overWorkday, List<Insertion.Timing> timings) {

        public Outcome {
            order = List.copyOf(order);
            timings = List.copyOf(timings);
        }

        /** Whether it is better than another, rules first. */
        public boolean beats(Outcome other) {
            return ORDERING.compare(this, other) < 0;
        }
    }

    private static final Comparator<Outcome> ORDERING = Comparator.comparingInt(Outcome::problems)
            .thenComparingLong(Outcome::lateSeconds)
            .thenComparingLong(Outcome::returnsAt)
            .thenComparingLong(Outcome::meters);

    /**
     * @param current how the stops ahead play out in the order they have now
     * @param proposed the best order found; the same as {@code current} when nothing beats it
     */
    public record Proposal(Outcome current, Outcome proposed) {

        public boolean changesOrder() {
            List<Visit> before = current.order();
            List<Visit> after = proposed.order();
            for (int i = 0; i < before.size(); i++) {
                if (!before.get(i).stopId().equals(after.get(i).stopId())) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Whether the new order gains something the dispatcher would notice: fewer rules broken, or else at least a
         * minute less late, or else back at least a minute sooner, or else at least 100 m less. Smaller differences
         * count as a tie and the next criterion decides, so seconds saved never pay for a later return.
         */
        public boolean worthApplying() {
            if (!changesOrder()) {
                return false;
            }
            if (proposed.problems() != current.problems()) {
                return proposed.problems() < current.problems();
            }
            long lessLate = current.lateSeconds() - proposed.lateSeconds();
            if (Math.abs(lessLate) >= NOTICEABLE_SECONDS) {
                return lessLate > 0;
            }
            long sooner = current.returnsAt() - proposed.returnsAt();
            if (Math.abs(sooner) >= NOTICEABLE_SECONDS) {
                return sooner > 0;
            }
            return current.meters() - proposed.meters() >= NOTICEABLE_METERS;
        }
    }

    /**
     * @param closedHours by stop, the spans when its zone keeps this vehicle out, {@code {from, to}} in seconds since
     *        midnight with {@code from < to}; stops left out are never closed
     */
    public static Proposal propose(RouteState route, Travel travel, Map<UUID, long[][]> closedHours) {
        Outcome current = evaluate(route, route.ahead(), travel, closedHours);
        if (route.ahead().size() < 2) {
            return new Proposal(current, current);
        }
        Outcome best = improve(current, route, travel, closedHours);
        for (List<Visit> guess : List.of(nearestFirst(route, travel), closingFirst(route))) {
            Outcome improved = improve(evaluate(route, guess, travel, closedHours), route, travel, closedHours);
            if (improved.beats(best)) {
                best = improved;
            }
        }
        return new Proposal(current, best);
    }

    /** How a given order of the stops ahead plays out. */
    public static Outcome evaluate(RouteState route, List<Visit> order, Travel travel, Map<UUID, long[][]> closedHours) {
        Replay replay = Insertion.replay(route, order, travel);
        int lateStops = 0;
        int zoneStops = 0;
        long lateSeconds = 0;
        List<Insertion.Timing> timings = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            if (replay.late()[i] > 0) {
                lateStops++;
                lateSeconds += replay.late()[i];
            }
            if (closedAt(closedHours.get(order.get(i).stopId()), replay.arrivals()[i])) {
                zoneStops++;
            }
            timings.add(new Insertion.Timing(order.get(i).stopId(), replay.arrivals()[i], replay.departures()[i]));
        }
        boolean overShift = route.endsAt() != null && replay.returnsAt() > route.endsAt();
        boolean overWorkday = route.maxWorkSeconds() != null
                && replay.returnsAt() - route.leftAt() > route.maxWorkSeconds();
        int problems = lateStops + zoneStops + (overShift ? 1 : 0) + (overWorkday ? 1 : 0);
        return new Outcome(order, problems, lateStops, zoneStops, lateSeconds, replay.returnsAt(), replay.meters(),
                overShift, overWorkday, timings);
    }

    static boolean closedAt(long[][] spans, long time) {
        if (spans == null) {
            return false;
        }
        long t = Math.floorMod(time, 86_400L);
        for (long[] span : spans) {
            if (t >= span[0] && t < span[1]) {
                return true;
            }
        }
        return false;
    }

    // Local search: relocate a run of one to three stops, or reverse a stretch, taking the first change that helps
    private static Outcome improve(Outcome start, RouteState route, Travel travel, Map<UUID, long[][]> closed) {
        Outcome best = start;
        int n = start.order().size();
        for (int round = 0; round < MAX_ROUNDS; round++) {
            Outcome found = null;
            search:
            for (int length = 1; length <= Math.min(3, n - 1); length++) {
                for (int from = 0; from + length <= n; from++) {
                    for (int to = 0; to <= n - length; to++) {
                        if (to == from) {
                            continue;
                        }
                        Outcome candidate = evaluate(route, relocated(best.order(), from, length, to), travel, closed);
                        if (candidate.beats(best)) {
                            found = candidate;
                            break search;
                        }
                    }
                }
            }
            if (found == null) {
                search:
                for (int i = 0; i < n - 1; i++) {
                    for (int j = i + 1; j < n; j++) {
                        Outcome candidate = evaluate(route, reversed(best.order(), i, j), travel, closed);
                        if (candidate.beats(best)) {
                            found = candidate;
                            break search;
                        }
                    }
                }
            }
            if (found == null) {
                return best;
            }
            best = found;
        }
        return best;
    }

    static List<Visit> relocated(List<Visit> order, int from, int length, int to) {
        List<Visit> rest = new ArrayList<>(order);
        List<Visit> run = new ArrayList<>(rest.subList(from, from + length));
        rest.subList(from, from + length).clear();
        rest.addAll(to, run);
        return rest;
    }

    static List<Visit> reversed(List<Visit> order, int i, int j) {
        List<Visit> result = new ArrayList<>(order);
        java.util.Collections.reverse(result.subList(i, j + 1));
        return result;
    }

    // Always the closest stop next, by driving time
    private static List<Visit> nearestFirst(RouteState route, Travel travel) {
        List<Visit> left = new ArrayList<>(route.ahead());
        List<Visit> order = new ArrayList<>();
        int at = route.startPoint();
        while (!left.isEmpty()) {
            int from = at;
            Visit next = left.stream().min(Comparator.comparingLong(visit -> travel.seconds(from, visit.point()))).orElseThrow();
            order.add(next);
            left.remove(next);
            at = next.point();
        }
        return order;
    }

    // The stop whose receiving hours end first goes first; stops that receive at any time go last
    private static List<Visit> closingFirst(RouteState route) {
        return route.ahead().stream()
                .sorted(Comparator.comparingLong((Visit visit) -> visit.windows().length == 0 ? Long.MAX_VALUE
                        : visit.windows()[visit.windows().length - 1][1]))
                .toList();
    }
}
