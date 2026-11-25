package com.irvinsegura.routeplanner.tracking.domain.model;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.shared.domain.ConflictException;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Where vehicles are and when they will arrive: which GPS points to trust, when a stopped vehicle has reached its next
 * stop, and the arrival estimate of every stop still to visit.
 */
public final class TrackingModel {

    /** Points less precise than this say little about where the vehicle is. */
    public static final double MAX_ACCURACY_METERS = 100;
    /** Faster than this between two points means one of them is wrong. */
    public static final double MAX_SPEED_MPS = 200 / 3.6;
    /** Below this a vehicle counts as stopped. */
    public static final double STOPPED_SPEED_MPS = 2;
    public static final Duration ARRIVAL_DWELL = Duration.ofMinutes(1);

    private static final double ROUGH_DETOUR_FACTOR = 1.3;
    private static final double ROUGH_SPEED_MPS = 25 / 3.6;

    private TrackingModel() {
    }

    /**
     * @param accuracyMeters null if the phone did not say
     * @param batteryPercent null if unknown
     */
    public record Ping(Instant recordedAt, GeoPoint point, Double accuracyMeters, Double speedMps, Double heading,
            Integer batteryPercent) {
    }

    /**
     * Consecutive points that agree with each other but not with the last point kept. If enough arrive, the last point
     * kept was the wrong one (a bad fix, or the phone moved without reporting); a lone spike never gets there.
     */
    public static final int JUMP_CONFIRMATIONS = 3;

    /**
     * @param kept the points worth keeping, oldest first
     * @param pending a jump waiting for confirmation, oldest first; hand it to the next call for the same route
     */
    public record Filtered(List<Ping> kept, List<Ping> pending) {
    }

    /**
     * The points worth keeping: imprecise ones are dropped, and so are points no newer than the last one kept, which
     * makes sending a batch again harmless. A point too far from the last one kept to have been driven waits instead;
     * it is dropped as a spike if the next point agrees with the last one kept, and it is kept (with those after it)
     * once {@link #JUMP_CONFIRMATIONS} consecutive points agree with each other.
     *
     * @param previous the last position kept before this batch; null if none
     * @param pending the jump left waiting by the previous call; empty if none
     */
    public static Filtered filter(Ping previous, List<Ping> pending, List<Ping> batch) {
        List<Ping> sorted = new ArrayList<>(batch);
        sorted.sort(Comparator.comparing(Ping::recordedAt));
        List<Ping> kept = new ArrayList<>();
        List<Ping> waiting = new ArrayList<>(pending);
        Ping last = previous;
        for (Ping ping : sorted) {
            if (ping.accuracyMeters() != null && ping.accuracyMeters() > MAX_ACCURACY_METERS) {
                continue;
            }
            if (last != null && !ping.recordedAt().isAfter(last.recordedAt())) {
                continue;
            }
            if (last == null || drivable(last, ping)) {
                kept.add(ping);
                last = ping;
                waiting.clear();
                continue;
            }
            if (!waiting.isEmpty()) {
                Ping tail = waiting.getLast();
                if (!ping.recordedAt().isAfter(tail.recordedAt())) {
                    continue;
                }
                if (!drivable(tail, ping)) {
                    waiting.clear();
                }
            }
            waiting.add(ping);
            if (waiting.size() >= JUMP_CONFIRMATIONS) {
                kept.addAll(waiting);
                last = waiting.getLast();
                waiting.clear();
            }
        }
        return new Filtered(List.copyOf(kept), List.copyOf(waiting));
    }

    private static boolean drivable(Ping from, Ping to) {
        double seconds = Duration.between(from.recordedAt(), to.recordedAt()).toMillis() / 1000.0;
        return from.point().distanceMetersTo(to.point()) / seconds <= MAX_SPEED_MPS;
    }

    /**
     * Whether the vehicle has been standing within the radius of the stop for at least {@link #ARRIVAL_DWELL}: then
     * the app proposes "I arrived" (the driver still confirms it).
     *
     * @param recent the route's latest points, any order
     */
    public static boolean dwellsAt(GeoPoint stop, int radiusMeters, List<Ping> recent) {
        List<Ping> newestFirst = new ArrayList<>(recent);
        newestFirst.sort(Comparator.comparing(Ping::recordedAt).reversed());
        Instant newest = null;
        Instant oldest = null;
        for (Ping ping : newestFirst) {
            boolean inside = ping.point().distanceMetersTo(stop) <= radiusMeters;
            boolean stopped = ping.speedMps() == null || ping.speedMps() < STOPPED_SPEED_MPS;
            if (!inside || !stopped) {
                break;
            }
            if (newest == null) {
                newest = ping.recordedAt();
            }
            oldest = ping.recordedAt();
        }
        return newest != null && Duration.between(oldest, newest).compareTo(ARRIVAL_DWELL) >= 0;
    }

    /**
     * A stop still to visit, in the order the route visits them.
     *
     * @param arrivedAt set if the driver is there now
     * @param windows empty receives at any time
     */
    public record OpenStop(UUID id, GeoPoint point, int serviceSeconds, List<TimeWindow> windows, Instant arrivedAt) {
    }

    /**
     * @param late arrives after the stop's last window closes
     */
    public record StopEta(UUID stopId, Instant eta, boolean late) {
    }

    /**
     * Arrival estimates from where the vehicle is now: drive each leg, wait for the window to open, serve, go on.
     *
     * @param legSeconds driving time from the vehicle to the first stop, then between consecutive stops
     */
    public static List<StopEta> estimate(Instant now, List<OpenStop> stops, long[] legSeconds, LocalDate serviceDate,
            ZoneId zone) {
        return estimate(now, stops, legSeconds, serviceDate, zone, null);
    }

    /**
     * As {@link #estimate(Instant, List, long[], LocalDate, ZoneId)}, with each leg made longer or shorter by the
     * traffic of the hour it starts.
     *
     * @param hourlyTraffic the factor of each hour of the service date's kind of day; null drives at the engine's times
     */
    public static List<StopEta> estimate(Instant now, List<OpenStop> stops, long[] legSeconds, LocalDate serviceDate,
            ZoneId zone, double[] hourlyTraffic) {
        if (legSeconds.length != stops.size()) {
            throw new IllegalArgumentException("One leg per stop");
        }
        long midnight = serviceDate.atStartOfDay(zone).toEpochSecond();
        List<StopEta> etas = new ArrayList<>();
        Instant clock = now;
        for (int i = 0; i < stops.size(); i++) {
            OpenStop stop = stops.get(i);
            long leg = TrafficProfile.scaled(legSeconds[i], hourlyTraffic, clock.getEpochSecond() - midnight);
            Instant arrival = stop.arrivedAt() != null ? stop.arrivedAt() : clock.plusSeconds(leg);
            Optional<TimeWindow> window = windowFor(stop.windows(), arrival, serviceDate, zone);
            Instant start = window.map(w -> later(arrivalTime(serviceDate, w.opens(), zone), arrival))
                    .orElse(arrival);
            etas.add(new StopEta(stop.id(), arrival, !stop.windows().isEmpty() && window.isEmpty()));
            Instant departure = start.plusSeconds(stop.serviceSeconds());
            // A driver already there leaves no earlier than now, however long the stop was supposed to take
            clock = stop.arrivedAt() != null ? later(departure, now) : departure;
        }
        return etas;
    }

    /**
     * Whether arriving then misses every window of the stop. A stop without windows is never late.
     */
    public static boolean late(Instant arrival, List<TimeWindow> windows, LocalDate serviceDate, ZoneId zone) {
        return !windows.isEmpty() && windowFor(windows, arrival, serviceDate, zone).isEmpty();
    }

    /**
     * Driving time when the routing engine cannot answer: the straight line made longer by the streets, at a city
     * speed. Good enough to keep an estimate moving until the engine is back.
     */
    public static long roughDrivingSeconds(GeoPoint from, GeoPoint to) {
        double meters = from.distanceMetersTo(to) * ROUGH_DETOUR_FACTOR;
        return Math.round(meters / ROUGH_SPEED_MPS);
    }

    /**
     * How far a point is from a path, in meters. Uses a flat projection around the point, which is exact enough at
     * city scale (a few kilometers).
     *
     * @return {@link Double#POSITIVE_INFINITY} for an empty path
     */
    public static double distanceToPathMeters(GeoPoint point, List<GeoPoint> path) {
        if (path.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        if (path.size() == 1) {
            return point.distanceMetersTo(path.getFirst());
        }
        double metersPerDegreeLat = 111_320;
        double metersPerDegreeLon = 111_320 * Math.cos(Math.toRadians(point.latitude()));
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i + 1 < path.size(); i++) {
            double ax = (path.get(i).longitude() - point.longitude()) * metersPerDegreeLon;
            double ay = (path.get(i).latitude() - point.latitude()) * metersPerDegreeLat;
            double bx = (path.get(i + 1).longitude() - point.longitude()) * metersPerDegreeLon;
            double by = (path.get(i + 1).latitude() - point.latitude()) * metersPerDegreeLat;
            double dx = bx - ax;
            double dy = by - ay;
            double lengthSquared = dx * dx + dy * dy;
            // The point is the origin: project it on the segment and clamp to its ends
            double t = lengthSquared == 0 ? 0 : Math.clamp(-(ax * dx + ay * dy) / lengthSquared, 0, 1);
            best = Math.min(best, Math.hypot(ax + t * dx, ay + t * dy));
        }
        return best;
    }

    /**
     * Whether the truck left the planned path: its last few positions, all precise enough to trust, are all farther
     * from it than the limit. A single bad fix or a short cut around a block does not count.
     */
    public static boolean offPath(List<Ping> newestLast, List<GeoPoint> path, int limitMeters) {
        if (newestLast.size() < OFF_PATH_CONFIRMATIONS) {
            return false;
        }
        return newestLast.subList(newestLast.size() - OFF_PATH_CONFIRMATIONS, newestLast.size()).stream()
                .allMatch(ping -> (ping.accuracyMeters() == null || ping.accuracyMeters() <= OFF_PATH_MAX_ACCURACY)
                        && distanceToPathMeters(ping.point(), path) > limitMeters);
    }

    public static final int OFF_PATH_CONFIRMATIONS = 3;

    /** How far an estimate moves from the first one before the customer hears the new time. */
    public static final Duration NOTICEABLE_SHIFT = Duration.ofMinutes(20);

    /** Whether the estimate moved, earlier or later, enough to tell the customer again. */
    public static boolean shifted(Instant promised, Instant eta) {
        return Duration.between(promised, eta).abs().compareTo(NOTICEABLE_SHIFT) >= 0;
    }
    private static final double OFF_PATH_MAX_ACCURACY = 50;

    // The first window that has not closed by the arrival; none if they all closed
    private static Optional<TimeWindow> windowFor(List<TimeWindow> windows, Instant arrival, LocalDate serviceDate,
            ZoneId zone) {
        return windows.stream()
                .sorted(Comparator.comparing(TimeWindow::opens))
                .filter(window -> !arrival.isAfter(arrivalTime(serviceDate, window.closes(), zone)))
                .findFirst();
    }

    private static Instant arrivalTime(LocalDate date, LocalTime time, ZoneId zone) {
        return ZonedDateTime.of(date, time, zone).toInstant();
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    /**
     * No route of the driver has that id, which looks the same as one of another driver.
     */
    public static final class TrackedRouteNotFoundException extends NotFoundException {

        public TrackedRouteNotFoundException(UUID routeId) {
            super("ROUTE_NOT_FOUND", "Route %s not found".formatted(routeId));
        }
    }

    public static final class RouteNotStartedException extends ConflictException {

        public RouteNotStartedException(UUID routeId) {
            super("ROUTE_NOT_STARTED", "Route %s has not started; its positions are not tracked yet".formatted(routeId));
        }
    }
}
