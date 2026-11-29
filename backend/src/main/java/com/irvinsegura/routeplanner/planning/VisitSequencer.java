package com.irvinsegura.routeplanner.planning;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * Orders a day of visits for people who carry no load, such as sales reps taking orders: the same optimizer as the
 * delivery routes, with each person's own stops, their hours and the stores' windows, and no capacity. Solves while
 * the caller waits, so it suits a few dozen stops per person.
 */
public interface VisitSequencer {

    /**
     * @param timeLimit the most it spends per person
     * @throws com.irvinsegura.routeplanner.shared.domain.UnavailableException if the routing engine cannot be reached
     */
    Sequence sequence(List<Worker> workers, List<Stop> stops, Duration timeLimit);

    /**
     * @param start where the day starts and ends
     * @param maxWorkMinutes the most the day may last, from leaving to coming back
     */
    record Worker(String id, GeoPoint start, LocalTime startsAt, LocalTime endsAt, int maxWorkMinutes) {
    }

    /**
     * @param workerId whose stop it is
     * @param windows when the store receives visits; empty for any time
     */
    record Stop(String id, String workerId, GeoPoint point, List<Window> windows, int serviceSeconds) {

        public Stop {
            windows = List.copyOf(windows);
        }
    }

    record Window(LocalTime opens, LocalTime closes) {
    }

    /**
     * @param routes by worker id, with the workers who have no stops left out
     * @param unscheduled the stops that do not fit their worker's day
     */
    record Sequence(Map<String, Route> routes, List<String> unscheduled) {

        public Sequence {
            routes = Map.copyOf(routes);
            unscheduled = List.copyOf(unscheduled);
        }
    }

    record Route(LocalTime leaves, LocalTime returns, long distanceMeters, List<StopTime> stops) {

        public Route {
            stops = List.copyOf(stops);
        }
    }

    record StopTime(String stopId, LocalTime arrives, LocalTime departs) {
    }
}
