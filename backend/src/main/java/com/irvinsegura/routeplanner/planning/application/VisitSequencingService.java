package com.irvinsegura.routeplanner.planning.application;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.planning.VisitSequencer;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingSolverConfig;
import com.irvinsegura.routeplanner.planning.domain.solver.TravelTimes;
import com.irvinsegura.routeplanner.planning.domain.solver.VehicleShift;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Each person's day solved on its own, as a route of a vehicle with room for everything: the stops are theirs alone,
 * so there is nothing to share out and one small problem per person solves faster than one with every stop pinned.
 * One travel matrix covers everybody.
 */
@Service
class VisitSequencingService implements VisitSequencer {

    private static final long[] NOTHING = {0};
    private static final long[] ROOM = {1};
    private static final int LAST_SECOND = 24 * 3600 - 1;

    private final TravelMatrixProvider travel;
    private final Organizations organizations;

    VisitSequencingService(TravelMatrixProvider travel, Organizations organizations) {
        this.travel = travel;
        this.organizations = organizations;
    }

    @Override
    public Sequence sequence(List<Worker> workers, List<Stop> stops, Duration timeLimit) {
        Map<String, Integer> workerIndex = new HashMap<>();
        List<GeoPoint> points = new ArrayList<>();
        for (Worker worker : workers) {
            workerIndex.put(worker.id(), points.size());
            points.add(worker.start());
        }
        List<Stop> known = stops.stream().filter(stop -> workerIndex.containsKey(stop.workerId())).toList();
        List<String> unscheduled = new ArrayList<>(stops.stream()
                .filter(stop -> !workerIndex.containsKey(stop.workerId()))
                .map(Stop::id)
                .toList());
        if (known.isEmpty()) {
            return new Sequence(Map.of(), unscheduled);
        }
        int firstStop = points.size();
        known.forEach(stop -> points.add(stop.point()));
        TravelMatrix matrix = travel.matrix(points);
        TravelTimes times = new TravelTimes(matrix.seconds(), matrix.meters());
        OperatingSettings settings = organizations.operatingSettings(TenantContext.requireOrganizationId());

        Map<String, Route> routes = new LinkedHashMap<>();
        for (Worker worker : workers) {
            List<Visit> visits = new ArrayList<>();
            for (int i = 0; i < known.size(); i++) {
                Stop stop = known.get(i);
                if (stop.workerId().equals(worker.id())) {
                    visits.add(visit(stop, firstStop + i));
                }
            }
            if (visits.isEmpty()) {
                continue;
            }
            int home = workerIndex.get(worker.id());
            VehicleShift shift = new VehicleShift(worker.id(), home, home, worker.startsAt().toSecondOfDay(),
                    worker.endsAt().toSecondOfDay(), worker.maxWorkMinutes() * 60L, ROOM, Set.of(), 0,
                    settings.costPerKmCents(), settings.costPerHourCents(), times);
            RoutePlan solved = SolverFactory.<RoutePlan>create(RoutingSolverConfig.create(timeLimit,
                            timeLimit.dividedBy(4)))
                    .buildSolver()
                    .solve(new RoutePlan(times, List.of(shift), visits, ConstraintWeightOverrides.none()));
            VehicleShift route = solved.getShifts().getFirst();
            // A store reached after it closes stays on the route: the rep may still find it open
            solved.getVisits().stream()
                    .filter(visit -> visit.getShift() == null)
                    .forEach(visit -> unscheduled.add(visit.getId()));
            List<StopTime> stopTimes = route.getVisits().stream()
                    .map(visit -> new StopTime(visit.getId(), time(visit.getServiceStart()),
                            time(visit.getDepartureTime())))
                    .toList();
            if (!stopTimes.isEmpty()) {
                routes.put(worker.id(), new Route(time(route.leaveTime()), time(route.returnTime()),
                        route.distanceMeters(), stopTimes));
            }
        }
        return new Sequence(routes, unscheduled);
    }

    private static Visit visit(Stop stop, int index) {
        long[][] windows = stop.windows().stream()
                .map(window -> new long[] {window.opens().toSecondOfDay(), window.closes().toSecondOfDay()})
                .toArray(long[][]::new);
        return new Visit(stop.id(), index, NOTHING, NOTHING, windows, stop.serviceSeconds(), Visit.Priority.NORMAL,
                Set.of(), 0);
    }

    private static LocalTime time(Long seconds) {
        return LocalTime.ofSecondOfDay(Math.clamp(seconds == null ? 0 : seconds, 0, LAST_SECOND));
    }
}
