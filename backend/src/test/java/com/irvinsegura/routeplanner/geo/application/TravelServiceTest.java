package com.irvinsegura.routeplanner.geo.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.domain.model.Leg;
import com.irvinsegura.routeplanner.geo.domain.model.LegTable;
import com.irvinsegura.routeplanner.geo.domain.port.LegCache;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class TravelServiceTest {

    private final CountingEngine engine = new CountingEngine();
    private final MemoryCache cache = new MemoryCache();
    private final TravelService travel = new TravelService(engine, cache);

    @Test
    void oneNewPlaceAsksOnlyForItsRowAndColumn() {
        List<GeoPoint> known = places(40);
        travel.matrix(known);
        engine.cells = 0;
        cache.saved = 0;

        List<GeoPoint> withNew = new ArrayList<>(known);
        withNew.add(new GeoPoint(19.9, -99.9));
        TravelMatrix matrix = travel.matrix(withNew);

        // 41 cells of its row and 40 of its column, not 41 x 41
        assertThat(engine.cells).isLessThanOrEqualTo(2 * 41);
        assertThat(cache.saved).isEqualTo(2 * 40);
        assertThat(matrix.seconds(0, 40)).isEqualTo(CountingEngine.seconds(known.get(0), withNew.get(40)));
        assertThat(matrix.seconds(40, 3)).isEqualTo(CountingEngine.seconds(withNew.get(40), known.get(3)));
        assertThat(matrix.seconds(2, 5)).isEqualTo(CountingEngine.seconds(known.get(2), known.get(5)));
    }

    @Test
    void theCoverHasAnEndOfEveryMissingLeg() {
        boolean[][] known = new boolean[5][5];
        for (boolean[] row : known) {
            java.util.Arrays.fill(row, true);
        }
        known[1][3] = false;
        known[4][1] = false;
        known[2][0] = false;

        var cover = TravelService.cover(known);

        assertThat(cover).contains(1).hasSizeLessThanOrEqualTo(2);
        assertThat(cover.contains(2) || cover.contains(0)).isTrue();
    }

    @Test
    void theTrucksPositionIsNeverCached() {
        List<GeoPoint> stops = places(5);
        List<GeoPoint> path = new ArrayList<>();
        path.add(new GeoPoint(19.55555, -99.55555));
        path.addAll(stops);

        long[] legs = travel.legSecondsFrom(path);

        assertThat(legs).hasSize(5);
        assertThat(legs[0]).isEqualTo(CountingEngine.seconds(path.get(0), stops.get(0)));
        assertThat(legs[2]).isEqualTo(CountingEngine.seconds(stops.get(1), stops.get(2)));
        assertThat(cache.legs.keySet()).noneMatch(key -> key.contains(path.get(0).key()));
    }

    private static List<GeoPoint> places(int n) {
        return IntStream.range(0, n).mapToObj(i -> new GeoPoint(19.0 + i * 0.01, -99.0 - i * 0.01)).toList();
    }

    private static final class CountingEngine implements RoutingEngine {

        private long cells;

        static long seconds(GeoPoint from, GeoPoint to) {
            return Math.round(from.distanceMetersTo(to) / 10) + 1;
        }

        @Override
        public String name() {
            return "test";
        }

        @Override
        public String profile() {
            return "car";
        }

        @Override
        public String mapVersion() {
            return "1";
        }

        @Override
        public boolean cacheable() {
            return true;
        }

        @Override
        public int maxTableSide() {
            return 100;
        }

        @Override
        public LegTable table(List<GeoPoint> sources, List<GeoPoint> destinations) {
            cells += (long) sources.size() * destinations.size();
            long[][] seconds = new long[sources.size()][destinations.size()];
            long[][] meters = new long[sources.size()][destinations.size()];
            for (int s = 0; s < sources.size(); s++) {
                for (int d = 0; d < destinations.size(); d++) {
                    seconds[s][d] = seconds(sources.get(s), destinations.get(d));
                    meters[s][d] = seconds[s][d] * 10;
                }
            }
            return new LegTable(seconds, meters);
        }

        @Override
        public List<GeoPoint> route(List<GeoPoint> waypoints) {
            return waypoints;
        }
    }

    private static final class MemoryCache implements LegCache {

        private final Map<String, Leg> legs = new HashMap<>();
        private int saved;

        @Override
        public List<Leg> find(RoutingEngine engine, Collection<String> placeKeys) {
            return legs.values().stream()
                    .filter(leg -> placeKeys.contains(leg.fromKey()) && placeKeys.contains(leg.toKey()))
                    .toList();
        }

        @Override
        public void save(RoutingEngine engine, Collection<Leg> learned) {
            learned.forEach(leg -> legs.putIfAbsent(leg.fromKey() + ">" + leg.toKey(), leg));
            saved += learned.size();
        }

        @Override
        public int deleteOlderThan(Instant before) {
            return 0;
        }
    }
}
