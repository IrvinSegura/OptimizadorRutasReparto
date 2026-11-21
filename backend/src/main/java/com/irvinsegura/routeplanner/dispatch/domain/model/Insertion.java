package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Where a last-minute stop fits best on a route already published: it is tried between every pair of stops still
 * ahead and the route is replayed with travel times, receiving hours and service times, the way the optimizer would
 * time it. Stops already visited, and the one the driver is at, stay where they are. Times are seconds since local
 * midnight of the service date; points are indexes into a travel matrix.
 */
public final class Insertion {

    private Insertion() {
    }

    /**
     * Travel between points of the matrix.
     */
    public interface Travel {

        long seconds(int from, int to);

        long meters(int from, int to);

        /** Leaving at that time of day; without traffic the same as {@link #seconds(int, int)}. */
        default long seconds(int from, int to, long departure) {
            return seconds(from, to);
        }

        /**
         * The matrix's legs, each made longer or shorter by the traffic of the hour it starts.
         *
         * @param matrix null when there is nothing to drive
         * @param hourlyTraffic 24 factors for the service date's kind of day; null for none
         */
        static Travel of(TravelMatrix matrix, double[] hourlyTraffic) {
            return new Travel() {
                @Override
                public long seconds(int from, int to) {
                    return matrix == null ? 0 : matrix.seconds(from, to);
                }

                @Override
                public long meters(int from, int to) {
                    return matrix == null ? 0 : matrix.meters(from, to);
                }

                @Override
                public long seconds(int from, int to, long departure) {
                    return TrafficProfile.scaled(seconds(from, to), hourlyTraffic, departure);
                }
            };
        }
    }

    /**
     * A place to visit: a stop still ahead, or the new one.
     *
     * @param stopId null for the new stop
     * @param windows {@code windows[i] = {opens, closes}}, sorted; empty receives at any time
     */
    public record Visit(UUID stopId, int sequence, int point, long[][] windows, long serviceSeconds, long[] delivery,
            long[] pickup) {
    }

    /**
     * A route as it stands.
     *
     * @param startPoint where it goes on from: the depot, or the last stop visited
     * @param startsAt when it goes on from there
     * @param leftAt when it left (or leaves) the depot, for the length of the workday
     * @param loadedStops every stop on the route that is not cancelled, visited ones included, in order: what the
     *        vehicle was loaded with
     * @param capacity null when unknown: capacity is not checked
     * @param endsAt when it must be back; null when unknown
     * @param maxWorkSeconds null when unknown
     */
    // depotPoint is where it returns at the end of the day, which may not be where it loaded
    public record RouteState(int depotPoint, int startPoint, long startsAt, long leftAt, List<Visit> ahead,
            List<Visit> loadedStops, int lastSequence, long[] capacity, Long endsAt, Long maxWorkSeconds,
            long toleranceSeconds) {

        public RouteState {
            ahead = List.copyOf(ahead);
            loadedStops = List.copyOf(loadedStops);
        }
    }

    /**
     * The new stop placed at one position.
     *
     * @param index where among the stops ahead: 0 goes first
     * @param sequence the sequence the new stop takes; the stops from there on move one place
     * @param newLate seconds the new stop arrives after its last window plus the tolerance
     * @param madeLate stops ahead that were on time and are now late
     * @param peakLoad the most the vehicle carries with the new stop, per dimension
     * @param timings when every stop ahead, the new one included, is reached and left, in the new order
     */
    public record Placement(int index, int sequence, long arrivesAt, long departsAt, long addedSeconds,
            long addedMeters, long newLate, int madeLate, long[] peakLoad, boolean overCapacity,
            long overShiftSeconds, long overWorkdaySeconds, List<Timing> timings) {

        /** How many rules it breaks; a placement that breaks none can go out as it is. */
        public int problems() {
            return (newLate > 0 ? 1 : 0) + madeLate + (overCapacity ? 1 : 0) + (overShiftSeconds > 0 ? 1 : 0)
                    + (overWorkdaySeconds > 0 ? 1 : 0);
        }
    }

    /**
     * @param stopId null for the new stop
     */
    public record Timing(UUID stopId, long arrivesAt, long departsAt) {
    }

    /**
     * Every position for the new stop on the route, best first: fewest rules broken, then least time added.
     */
    public static List<Placement> placements(RouteState route, Visit added, Travel travel) {
        Replay without = replay(route, route.ahead(), travel);
        List<Placement> placements = new ArrayList<>();
        for (int index = 0; index <= route.ahead().size(); index++) {
            List<Visit> order = new ArrayList<>(route.ahead());
            order.add(index, added);
            Replay with = replay(route, order, travel);
            int madeLate = 0;
            for (int i = 0; i < order.size(); i++) {
                if (i == index) {
                    continue;
                }
                int before = i < index ? i : i - 1;
                if (with.late[i] > 0 && without.late[before] == 0) {
                    madeLate++;
                }
            }
            long[] peak = peakLoad(route, added);
            boolean overCapacity = false;
            if (route.capacity() != null) {
                for (int d = 0; d < Math.min(peak.length, route.capacity().length); d++) {
                    overCapacity |= peak[d] > route.capacity()[d];
                }
            }
            long overShift = route.endsAt() == null ? 0 : Math.max(0, with.returnsAt - route.endsAt())
                    - Math.max(0, without.returnsAt - route.endsAt());
            long workday = with.returnsAt - route.leftAt();
            long overWorkday = route.maxWorkSeconds() == null ? 0
                    : Math.max(0, workday - route.maxWorkSeconds())
                            - Math.max(0, without.returnsAt - route.leftAt() - route.maxWorkSeconds());
            int sequence = index < route.ahead().size() ? route.ahead().get(index).sequence() : route.lastSequence() + 1;
            List<Timing> timings = new ArrayList<>();
            for (int i = 0; i < order.size(); i++) {
                timings.add(new Timing(order.get(i).stopId(), with.arrivals[i], with.departures[i]));
            }
            placements.add(new Placement(index, sequence, with.arrivals[index], with.departures[index],
                    with.returnsAt - without.returnsAt, with.meters - without.meters, with.late[index], madeLate, peak,
                    overCapacity, Math.max(0, overShift), Math.max(0, overWorkday), List.copyOf(timings)));
        }
        placements.sort(Comparator.comparingInt(Placement::problems)
                .thenComparingLong(Placement::addedSeconds)
                .thenComparingLong(Placement::addedMeters)
                .thenComparingInt(Placement::index));
        return placements;
    }

    /**
     * When service starts after arriving: at the first window still open, waiting if it has not opened yet; after
     * every window closed, on arrival.
     */
    static long serviceStart(long arrival, long[][] windows) {
        for (long[] window : windows) {
            if (arrival <= window[1]) {
                return Math.max(arrival, window[0]);
            }
        }
        return arrival;
    }

    record Replay(long[] arrivals, long[] departures, long[] late, long returnsAt, long meters) {
    }

    static Replay replay(RouteState route, List<Visit> order, Travel travel) {
        long[] arrivals = new long[order.size()];
        long[] departures = new long[order.size()];
        long[] late = new long[order.size()];
        long time = route.startsAt();
        long meters = 0;
        int at = route.startPoint();
        for (int i = 0; i < order.size(); i++) {
            Visit visit = order.get(i);
            long arrival = time + travel.seconds(at, visit.point(), time);
            meters += travel.meters(at, visit.point());
            arrivals[i] = arrival;
            departures[i] = serviceStart(arrival, visit.windows()) + visit.serviceSeconds();
            if (visit.windows().length > 0) {
                long lastClose = visit.windows()[visit.windows().length - 1][1];
                late[i] = Math.max(0, arrival - lastClose - route.toleranceSeconds());
            }
            time = departures[i];
            at = visit.point();
        }
        long returnsAt = time + travel.seconds(at, route.depotPoint(), time);
        meters += travel.meters(at, route.depotPoint());
        return new Replay(arrivals, departures, late, returnsAt, meters);
    }

    // Everything it was loaded with plus the new delivery; the peak may come later with collected returns
    private static long[] peakLoad(RouteState route, Visit added) {
        int dimensions = added.delivery().length;
        long[] load = new long[dimensions];
        List<Visit> all = new ArrayList<>(route.loadedStops());
        all.add(added);
        for (Visit visit : all) {
            for (int d = 0; d < Math.min(dimensions, visit.delivery().length); d++) {
                load[d] += visit.delivery()[d];
            }
        }
        long[] peak = load.clone();
        for (Visit visit : all) {
            for (int d = 0; d < dimensions; d++) {
                long delivered = d < visit.delivery().length ? visit.delivery()[d] : 0;
                long collected = d < visit.pickup().length ? visit.pickup()[d] : 0;
                load[d] += collected - delivered;
                peak[d] = Math.max(peak[d], load[d]);
            }
        }
        return peak;
    }
}
