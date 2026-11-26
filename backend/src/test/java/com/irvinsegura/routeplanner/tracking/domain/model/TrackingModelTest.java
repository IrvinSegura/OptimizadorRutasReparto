package com.irvinsegura.routeplanner.tracking.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Filtered;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.OpenStop;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Ping;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.StopEta;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackingModelTest {

    private static final Instant T0 = Instant.parse("2026-11-11T15:00:00Z");
    private static final GeoPoint DEPOT = new GeoPoint(19.4326, -99.1332);
    // About 11 km north of the depot
    private static final GeoPoint FAR = new GeoPoint(19.5326, -99.1332);

    @Test
    void dropsImprecisePointsAndPointsNoNewerThanTheLastOneKept() {
        Ping last = ping(0, DEPOT);
        Filtered filtered = TrackingModel.filter(last, List.of(), List.of(
                ping(-10, DEPOT), ping(0, DEPOT), imprecise(10, DEPOT), ping(20, north(DEPOT, 100))));

        assertThat(filtered.kept()).extracting(Ping::recordedAt).containsExactly(T0.plusSeconds(20));
        assertThat(filtered.pending()).isEmpty();
    }

    @Test
    void sendingTheSameBatchAgainKeepsNothing() {
        List<Ping> batch = List.of(ping(10, north(DEPOT, 50)), ping(20, north(DEPOT, 100)));
        Filtered first = TrackingModel.filter(ping(0, DEPOT), List.of(), batch);

        Filtered again = TrackingModel.filter(first.kept().getLast(), first.pending(), batch);

        assertThat(first.kept()).hasSize(2);
        assertThat(again.kept()).isEmpty();
    }

    @Test
    void aLoneSpikeIsDropped() {
        Filtered filtered = TrackingModel.filter(ping(0, DEPOT), List.of(), List.of(
                ping(10, FAR), ping(20, north(DEPOT, 100)), ping(30, north(DEPOT, 200))));

        assertThat(filtered.kept()).extracting(Ping::point)
                .containsExactly(north(DEPOT, 100), north(DEPOT, 200));
        assertThat(filtered.pending()).isEmpty();
    }

    @Test
    void aJumpConfirmedByConsecutivePointsIsKeptEvenAcrossBatches() {
        Ping depot = ping(0, DEPOT);
        Filtered first = TrackingModel.filter(depot, List.of(), List.of(ping(10, FAR), ping(20, north(FAR, 100))));
        assertThat(first.kept()).isEmpty();
        assertThat(first.pending()).hasSize(2);

        Filtered second = TrackingModel.filter(depot, first.pending(), List.of(ping(30, north(FAR, 200)),
                ping(40, north(FAR, 300))));

        assertThat(second.kept()).extracting(Ping::point)
                .containsExactly(FAR, north(FAR, 100), north(FAR, 200), north(FAR, 300));
        assertThat(second.pending()).isEmpty();
    }

    @Test
    void pointsThatDisagreeWithEachOtherNeverConfirmAJump() {
        GeoPoint west = new GeoPoint(19.4326, -99.2332);
        Filtered filtered = TrackingModel.filter(ping(0, DEPOT), List.of(), List.of(
                ping(10, FAR), ping(20, west), ping(30, FAR), ping(40, west)));

        assertThat(filtered.kept()).isEmpty();
        assertThat(filtered.pending()).hasSize(1);
    }

    @Test
    void theFirstPointOfARouteIsKeptWherever() {
        Filtered filtered = TrackingModel.filter(null, List.of(), List.of(ping(0, FAR)));

        assertThat(filtered.kept()).hasSize(1);
    }

    @Test
    void proposesArrivalOnlyAfterStandingInsideTheRadiusLongEnough() {
        GeoPoint stop = DEPOT;
        List<Ping> brief = List.of(ping(0, north(stop, 10)), ping(30, north(stop, 5)));
        List<Ping> long_ = List.of(ping(0, north(stop, 10)), ping(30, north(stop, 5)), ping(60, stop));
        List<Ping> outside = List.of(ping(0, north(stop, 500)), ping(60, north(stop, 400)));

        assertThat(TrackingModel.dwellsAt(stop, 50, brief)).isFalse();
        assertThat(TrackingModel.dwellsAt(stop, 50, long_)).isTrue();
        assertThat(TrackingModel.dwellsAt(stop, 50, outside)).isFalse();
    }

    @Test
    void estimatesWaitForTheWindowAndFlagLateStops() {
        ZoneId zone = ZoneId.of("America/Mexico_City");
        LocalDate day = LocalDate.of(2026, 11, 11);
        // 15:00Z is 09:00 in Mexico City
        OpenStop opensAtTen = new OpenStop(UUID.randomUUID(), DEPOT, 600,
                List.of(new TimeWindow(LocalTime.of(10, 0), LocalTime.of(12, 0))), null);
        OpenStop closedAtNine = new OpenStop(UUID.randomUUID(), FAR, 300,
                List.of(new TimeWindow(LocalTime.of(8, 0), LocalTime.of(9, 0))), null);

        List<StopEta> etas = TrackingModel.estimate(T0, List.of(opensAtTen, closedAtNine), new long[] {600, 900},
                day, zone);

        assertThat(etas.get(0).eta()).isEqualTo(T0.plusSeconds(600));
        assertThat(etas.get(0).late()).isFalse();
        // Waits until 10:00, serves 10 minutes, drives 15
        assertThat(etas.get(1).eta()).isEqualTo(Instant.parse("2026-11-11T16:25:00Z"));
        assertThat(etas.get(1).late()).isTrue();
    }

    @Test
    void trafficStretchesEachLegByTheHourItStarts() {
        ZoneId zone = ZoneId.of("America/Mexico_City");
        LocalDate day = LocalDate.of(2026, 11, 11);
        double[] hourly = new double[24];
        java.util.Arrays.fill(hourly, 1.0);
        // 09:00 is 50 % slower, from 10:00 on as the engine says
        hourly[9] = 1.5;
        OpenStop first = new OpenStop(UUID.randomUUID(), DEPOT, 1200, List.of(), null);
        OpenStop second = new OpenStop(UUID.randomUUID(), FAR, 0, List.of(), null);

        List<StopEta> etas = TrackingModel.estimate(T0, List.of(first, second), new long[] {1200, 1200}, day, zone,
                hourly);

        // Leaves at 09:00: 30 minutes instead of 20; serves 20 and leaves at 09:50, still in the slow hour
        assertThat(etas.get(0).eta()).isEqualTo(T0.plusSeconds(1800));
        assertThat(etas.get(1).eta()).isEqualTo(T0.plusSeconds(3000 + 1800));
        // Without traffic it is the engine's times
        assertThat(TrackingModel.estimate(T0, List.of(first, second), new long[] {1200, 1200}, day, zone, null)
                .get(0).eta()).isEqualTo(T0.plusSeconds(1200));
    }

    private static Ping ping(long seconds, GeoPoint point) {
        return new Ping(T0.plusSeconds(seconds), point, 10.0, 0.0, null, null);
    }

    private static Ping imprecise(long seconds, GeoPoint point) {
        return new Ping(T0.plusSeconds(seconds), point, 500.0, 0.0, null, null);
    }

    // Roughly that many meters north
    private static GeoPoint north(GeoPoint from, double meters) {
        return new GeoPoint(from.latitude() + meters / 111_320.0, from.longitude());
    }
}
