package com.irvinsegura.routeplanner.geo.application;

import com.irvinsegura.routeplanner.geo.RouteGeometryProvider;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.geo.domain.model.Leg;
import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.model.TooManyPlacesException;
import com.irvinsegura.routeplanner.geo.domain.port.LegCache;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Travel matrices and route geometry from the configured routing engine. Large matrices are requested in blocks the
 * engine accepts, and for engines worth caching only the legs never seen before are requested.
 */
@Service
public class TravelService implements TravelMatrixProvider, RouteGeometryProvider {

    /**
     * Different places one matrix may have: 1,500 places are two 18 MB tables, and the solvers copy them; a few
     * thousand would run a 6 GB server out of memory with several plans solving at once.
     */
    public static final int MAX_PLACES = 1_500;

    private final RoutingEngine engine;
    private final LegCache cache;

    TravelService(RoutingEngine engine, LegCache cache) {
        this.engine = engine;
        this.cache = cache;
    }

    @Override
    public TravelMatrix matrix(List<GeoPoint> points) {
        int n = points.size();
        // Repeated places (two customers in the same building) are looked up once
        Map<String, GeoPoint> places = new LinkedHashMap<>();
        for (GeoPoint point : points) {
            places.putIfAbsent(point.key(), point);
        }
        if (places.size() > MAX_PLACES) {
            throw new TooManyPlacesException(places.size(), MAX_PLACES);
        }
        Map<String, Integer> index = new HashMap<>();
        List<GeoPoint> distinct = new ArrayList<>(places.values());
        List<String> keys = new ArrayList<>(places.keySet());
        for (int i = 0; i < keys.size(); i++) {
            index.put(keys.get(i), i);
        }
        LegTable distinctTable = engine.cacheable() ? cachedTable(distinct, keys, index) : blocks(distinct, distinct);

        long[][] seconds = new long[n][n];
        long[][] meters = new long[n][n];
        for (int i = 0; i < n; i++) {
            int from = index.get(points.get(i).key());
            for (int j = 0; j < n; j++) {
                int to = index.get(points.get(j).key());
                if (from != to) {
                    seconds[i][j] = distinctTable.seconds()[from][to];
                    meters[i][j] = distinctTable.meters()[from][to];
                }
            }
        }
        return new TravelMatrix(seconds, meters);
    }

    @Override
    public List<GeoPoint> geometry(List<GeoPoint> waypoints) {
        if (waypoints.size() < 2) {
            return List.copyOf(waypoints);
        }
        int chunk = Math.max(2, engine.maxTableSide());
        List<GeoPoint> line = new ArrayList<>();
        // Consecutive chunks share their boundary waypoint so the line stays continuous
        for (int start = 0; start < waypoints.size() - 1; start += chunk - 1) {
            List<GeoPoint> part = waypoints.subList(start, Math.min(waypoints.size(), start + chunk));
            List<GeoPoint> segment = engine.route(part);
            line.addAll(line.isEmpty() ? segment : segment.subList(Math.min(1, segment.size()), segment.size()));
        }
        return line;
    }

    private LegTable cachedTable(List<GeoPoint> distinct, List<String> keys, Map<String, Integer> index) {
        int n = distinct.size();
        long[][] seconds = new long[n][n];
        long[][] meters = new long[n][n];
        boolean[][] known = new boolean[n][n];
        for (Leg leg : cache.find(engine, keys)) {
            int from = index.get(leg.fromKey());
            int to = index.get(leg.toKey());
            seconds[from][to] = leg.seconds();
            meters[from][to] = leg.meters();
            known[from][to] = true;
        }
        Set<Integer> fresh = cover(known);
        if (fresh.isEmpty()) {
            return new LegTable(seconds, meters);
        }
        List<Integer> freshList = List.copyOf(fresh);
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            all.add(i);
        }
        List<Leg> learned = new ArrayList<>();
        fill(freshList, all, distinct, keys, seconds, meters, known, learned);
        List<Integer> others = all.stream().filter(i -> !fresh.contains(i)).toList();
        fill(others, freshList, distinct, keys, seconds, meters, known, learned);
        cache.save(engine, learned);
        return new LegTable(seconds, meters);
    }

    /**
     * Few places whose rows and columns, asked to the engine, give every missing leg: each missing leg has at least
     * one end among them. Picking the place with the most missing legs first, one new customer among 400 known ones
     * costs one row and one column (about 800 legs) instead of the whole 400 x 400 matrix.
     */
    static Set<Integer> cover(boolean[][] known) {
        int n = known.length;
        int[] missing = new int[n];
        boolean[][] open = new boolean[n][n];
        int left = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (i != j && !known[i][j]) {
                    open[i][j] = true;
                    missing[i]++;
                    missing[j]++;
                    left++;
                }
            }
        }
        Set<Integer> chosen = new LinkedHashSet<>();
        while (left > 0) {
            int best = 0;
            for (int i = 1; i < n; i++) {
                if (missing[i] > missing[best]) {
                    best = i;
                }
            }
            chosen.add(best);
            for (int other = 0; other < n; other++) {
                if (open[best][other]) {
                    open[best][other] = false;
                    missing[best]--;
                    missing[other]--;
                    left--;
                }
                if (open[other][best]) {
                    open[other][best] = false;
                    missing[best]--;
                    missing[other]--;
                    left--;
                }
            }
        }
        return chosen;
    }

    @Override
    public long[] legSecondsFrom(List<GeoPoint> path) {
        long[] legs = new long[Math.max(0, path.size() - 1)];
        if (legs.length == 0) {
            return legs;
        }
        GeoPoint origin = path.getFirst();
        List<GeoPoint> places = path.subList(1, path.size());
        legs[0] = origin.key().equals(places.getFirst().key()) ? 0
                : engine.table(List.of(origin), List.of(places.getFirst())).seconds()[0][0];
        if (places.size() > 1) {
            TravelMatrix between = matrix(places);
            for (int i = 1; i < legs.length; i++) {
                legs[i] = between.seconds(i - 1, i);
            }
        }
        return legs;
    }

    /**
     * Forgets legs computed before a time, so places nobody visits anymore do not stay in the cache forever; legs
     * still in use are asked again once.
     */
    public int forgetLegsComputedBefore(Instant before) {
        return cache.deleteOlderThan(before);
    }

    private void fill(List<Integer> sources, List<Integer> destinations, List<GeoPoint> distinct, List<String> keys,
            long[][] seconds, long[][] meters, boolean[][] known, List<Leg> learned) {
        if (sources.isEmpty() || destinations.isEmpty()) {
            return;
        }
        LegTable table = blocks(sources.stream().map(distinct::get).toList(),
                destinations.stream().map(distinct::get).toList());
        for (int s = 0; s < sources.size(); s++) {
            for (int d = 0; d < destinations.size(); d++) {
                int from = sources.get(s);
                int to = destinations.get(d);
                if (from != to && !known[from][to]) {
                    seconds[from][to] = table.seconds()[s][d];
                    meters[from][to] = table.meters()[s][d];
                    known[from][to] = true;
                    // Only legs that were missing are written; the rest of the row is already cached
                    learned.add(new Leg(keys.get(from), keys.get(to), seconds[from][to], meters[from][to]));
                }
            }
        }
    }

    // Splits a large request into source and destination blocks the engine accepts
    private LegTable blocks(List<GeoPoint> sources, List<GeoPoint> destinations) {
        int side = engine.maxTableSide();
        long[][] seconds = new long[sources.size()][destinations.size()];
        long[][] meters = new long[sources.size()][destinations.size()];
        for (int s0 = 0; s0 < sources.size(); s0 += side) {
            List<GeoPoint> sourceBlock = sources.subList(s0, Math.min(sources.size(), s0 + side));
            for (int d0 = 0; d0 < destinations.size(); d0 += side) {
                List<GeoPoint> destinationBlock = destinations.subList(d0, Math.min(destinations.size(), d0 + side));
                LegTable block = engine.table(sourceBlock, destinationBlock);
                for (int s = 0; s < sourceBlock.size(); s++) {
                    System.arraycopy(block.seconds()[s], 0, seconds[s0 + s], d0, destinationBlock.size());
                    System.arraycopy(block.meters()[s], 0, meters[s0 + s], d0, destinationBlock.size());
                }
            }
        }
        return new LegTable(seconds, meters);
    }
}
