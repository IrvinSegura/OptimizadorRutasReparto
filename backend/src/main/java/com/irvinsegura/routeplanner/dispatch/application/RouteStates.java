package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PlanLimits;
import com.irvinsegura.routeplanner.planning.PublishedPlans.ShiftLimits;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where a published route stands, replayed the way the optimizer times it: stops already visited and the one the
 * driver is at stay put, and the route goes on from the last of them at the current time. A route not started yet
 * goes on from its depot at its planned start, or now if that already passed: it cannot leave in the past.
 */
final class RouteStates {

    private RouteStates() {
    }

    /**
     * @param shift what bounds the vehicle; null when the plan no longer says
     * @param ahead the stops still to visit, in their current order, as their visits are listed in the state
     */
    record Built(Route route, RouteState state, PlanLimits limits, ShiftLimits shift, List<Stop> ahead) {
    }

    /**
     * Adds the route's places to {@code points}, the travel matrix still to be computed, and replays where it
     * stands.
     */
    static Built build(Route route, List<Stop> stops, PlanLimits limits, List<GeoPoint> points, Instant now,
            ZoneId zone, int dimensions) {
        long midnight = route.serviceDate().atStartOfDay(zone).toEpochSecond();
        int depot = points.size();
        points.add(route.depot());
        int end = depot;
        if (route.returnDepot() != null) {
            end = points.size();
            points.add(route.returnDepot());
        }
        List<Stop> live = stops.stream().filter(stop -> stop.status() != StopStatus.CANCELLED).toList();
        int start = depot;
        long startsAt;
        long leftAt;
        List<Stop> ahead = new ArrayList<>();
        Stop lastFixed = null;
        for (Stop stop : live) {
            boolean fixed = !stop.status().isOpen() || stop.status() == StopStatus.ARRIVED;
            if (fixed) {
                lastFixed = stop;
            }
        }
        boolean passedFixed = lastFixed == null;
        for (Stop stop : live) {
            if (passedFixed && stop.status().isOpen() && stop.status() != StopStatus.ARRIVED) {
                ahead.add(stop);
            }
            if (stop == lastFixed) {
                passedFixed = true;
            }
        }
        if (route.status() == RouteStatus.ASSIGNED) {
            startsAt = Math.max(route.plannedStart().getEpochSecond(), now.getEpochSecond()) - midnight;
            leftAt = startsAt;
        } else {
            leftAt = (route.startedAt() == null ? route.plannedStart() : route.startedAt()).getEpochSecond() - midnight;
            long nowSeconds = now.getEpochSecond() - midnight;
            if (lastFixed != null) {
                start = points.size();
                points.add(lastFixed.point());
                long done = lastFixed.completedAt() != null
                        ? lastFixed.completedAt().getEpochSecond() - midnight
                        : (lastFixed.arrivedAt() == null ? nowSeconds
                                : lastFixed.arrivedAt().getEpochSecond() - midnight + lastFixed.serviceSeconds());
                startsAt = Math.max(nowSeconds, done);
            } else {
                startsAt = Math.max(nowSeconds, leftAt);
            }
        }
        List<Visit> aheadVisits = new ArrayList<>();
        for (Stop stop : ahead) {
            int point = points.size();
            points.add(stop.point());
            aheadVisits.add(visit(stop, point, dimensions));
        }
        List<Visit> loaded = live.stream().map(stop -> visit(stop, -1, dimensions)).toList();
        ShiftLimits shift = limits == null ? null : limits.shifts().get(route.vehicleId());
        long[] capacity = shift == null ? null : shift.capacity().stream().mapToLong(Long::longValue).toArray();
        Long endsAt = shift == null ? null : shift.endsAt();
        Long maxWork = shift == null ? null : shift.maxWorkMinutes() * 60L;
        long tolerance = limits == null ? 0 : limits.windowToleranceMinutes() * 60L;
        int lastSequence = stops.stream().mapToInt(Stop::sequence).max().orElse(0);
        RouteState state = new RouteState(end, start, startsAt, leftAt, aheadVisits, loaded, lastSequence,
                capacity, endsAt, maxWork, tolerance);
        return new Built(route, state, limits, shift, List.copyOf(ahead));
    }

    static Visit visit(Stop stop, int point, int dimensions) {
        return new Visit(stop.id(), stop.sequence(), point, windows(stop.snapshot().windows()), stop.serviceSeconds(),
                sized(stop.snapshot().delivery(), dimensions), sized(stop.snapshot().pickup(), dimensions));
    }

    static long[][] windows(List<TimeWindow> windows) {
        return windows.stream()
                .map(window -> new long[] {window.opens().toSecondOfDay(), window.closes().toSecondOfDay()})
                .sorted(Comparator.comparingLong(window -> window[0]))
                .toArray(long[][]::new);
    }

    static long[] sized(List<Long> quantities, int dimensions) {
        long[] values = new long[dimensions];
        for (int i = 0; i < Math.min(dimensions, quantities.size()); i++) {
            values[i] = quantities.get(i);
        }
        return values;
    }

    static Instant at(LocalDate day, ZoneId zone, long secondsOfDay) {
        return day.atStartOfDay(zone).plus(Duration.ofSeconds(secondsOfDay)).toInstant();
    }
}
