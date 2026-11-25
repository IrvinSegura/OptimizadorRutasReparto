package com.irvinsegura.routeplanner.analytics.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.Backtest;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import com.irvinsegura.routeplanner.geo.TrafficProfile.DayKind;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class TrafficLearningTest {

    private static final ZoneId MONTERREY = ZoneId.of("America/Monterrey");
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 11, 13);

    @Test
    void eachBandLearnsHowMuchLongerItsLegsTake() {
        List<LegObservation> legs = city(new Random(7), LAST_DAY.minusDays(55), LAST_DAY);

        List<Factor> factors = TrafficLearning.learn(legs, MONTERREY);

        assertThat(factor(factors, DayKind.WEEKDAY, 7).factor()).isCloseTo(1.6, within(0.08));
        assertThat(factor(factors, DayKind.WEEKDAY, 9).factor()).isCloseTo(1.1, within(0.08));
        assertThat(factor(factors, DayKind.WEEKDAY, 16).factor()).isCloseTo(1.4, within(0.08));
        assertThat(factor(factors, DayKind.WEEKDAY, 7).samples()).isGreaterThanOrEqualTo(TrafficLearning.MIN_SAMPLES);
        // Saturdays drive lighter at every hour
        assertThat(factor(factors, DayKind.SATURDAY, 9).factor()).isLessThan(1.05);
    }

    @Test
    void aBandWithFewLegsBorrowsItsWholeDay() {
        List<LegObservation> legs = new ArrayList<>();
        Instant monday = LAST_DAY.with(DayOfWeek.MONDAY).atTime(10, 0).atZone(MONTERREY).toInstant();
        for (int i = 0; i < 30; i++) {
            legs.add(leg(monday.plusSeconds(60L * i), 600, 720, 300));
        }
        // Two legs at 17:00 are too few for their band
        Instant evening = LAST_DAY.with(DayOfWeek.MONDAY).atTime(17, 0).atZone(MONTERREY).toInstant();
        legs.add(leg(evening, 600, 1200, 300));
        legs.add(leg(evening.plusSeconds(900), 600, 1200, 300));

        List<Factor> factors = TrafficLearning.learn(legs, MONTERREY);

        Factor afternoon = factor(factors, DayKind.WEEKDAY, 16);
        assertThat(afternoon.samples()).isZero();
        assertThat(afternoon.factor()).isCloseTo(1.24, within(0.02));
        assertThat(factor(factors, DayKind.WEEKDAY, 9).samples()).isEqualTo(30);
    }

    @Test
    void legsThatHidABreakOrABadEstimateTeachNothing() {
        Instant monday = LAST_DAY.with(DayOfWeek.MONDAY).atTime(10, 0).atZone(MONTERREY).toInstant();
        List<LegObservation> legs = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            legs.add(leg(monday.plusSeconds(60L * i), 600, 660, 300));
            // Lunch inside the leg, and a leg next door
            legs.add(leg(monday.plusSeconds(60L * i), 600, 4_000, 300));
            legs.add(leg(monday.plusSeconds(60L * i), 60, 400, 300));
        }

        assertThat(factor(TrafficLearning.learn(legs, MONTERREY), DayKind.WEEKDAY, 9).factor()).isEqualTo(1.1);
    }

    @Test
    void theFactorsLearnedBeforeMakeTheNextWeeksEstimatesCloser() {
        List<LegObservation> legs = city(new Random(11), LAST_DAY.minusDays(55), LAST_DAY);

        Backtest test = TrafficLearning.backtest(legs, LAST_DAY.minusDays(55), LAST_DAY, MONTERREY).orElseThrow();

        assertThat(test.testedFrom()).isEqualTo(LAST_DAY.minusDays(13));
        assertThat(test.trainedTo()).isEqualTo(LAST_DAY.minusDays(14));
        assertThat(test.routes()).isPositive();
        assertThat(test.legErrorAfter()).isLessThan(test.legErrorBefore() * 0.7);
        assertThat(test.etaErrorAfter()).isLessThan(test.etaErrorBefore() * 0.5);
    }

    @Test
    void withoutLegsOnBothSidesThereIsNothingToTry() {
        List<LegObservation> recentOnly = city(new Random(3), LAST_DAY.minusDays(5), LAST_DAY);

        assertThat(TrafficLearning.backtest(recentOnly, LAST_DAY.minusDays(55), LAST_DAY, MONTERREY)).isEmpty();
        assertThat(TrafficLearning.backtest(List.of(), LAST_DAY.minusDays(55), LAST_DAY, MONTERREY)).isEmpty();
    }

    /**
     * A synthetic city: six routes a day, half leaving at 7:30 and half at 15:30, visit 12 stops 4 to 15 minutes
     * apart by the engine.
     * Weekdays are 60 % slower at 7–9 and 40 % at 16–20, 10 % the rest; Saturdays barely slower; Sundays off.
     * Each leg varies ±15 % around that.
     */
    public static List<LegObservation> city(Random random, LocalDate from, LocalDate to) {
        List<LegObservation> legs = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            for (int route = 0; route < 6; route++) {
                UUID routeId = UUID.randomUUID();
                LocalTime leaves = route % 2 == 0 ? LocalTime.of(7, 30) : LocalTime.of(15, 30);
                Instant clock = day.atTime(leaves).atZone(MONTERREY).toInstant().plusSeconds(random.nextInt(600));
                for (int stop = 0; stop < 12; stop++) {
                    int estimated = 240 + random.nextInt(660);
                    int hour = clock.atZone(MONTERREY).getHour();
                    double traffic = slowdown(day.getDayOfWeek(), hour) * (0.85 + random.nextDouble() * 0.3);
                    int actual = (int) Math.round(estimated * traffic);
                    int service = 300 + random.nextInt(600);
                    Instant arrived = clock.plusSeconds(actual);
                    legs.add(new LegObservation(UUID.randomUUID(), routeId, day, clock, arrived, estimated, actual,
                            service));
                    clock = arrived.plusSeconds(service);
                }
            }
        }
        return legs;
    }

    private static double slowdown(DayOfWeek day, int hour) {
        if (day == DayOfWeek.SATURDAY) {
            return 1.0;
        }
        if (hour >= 7 && hour < 9) {
            return 1.6;
        }
        return hour >= 16 && hour < 20 ? 1.4 : 1.1;
    }

    private static LegObservation leg(Instant departed, int estimated, int actual, int service) {
        return new LegObservation(UUID.randomUUID(), UUID.randomUUID(), LAST_DAY, departed,
                departed.plusSeconds(actual), estimated, actual, service);
    }

    private static Factor factor(List<Factor> factors, DayKind kind, int band) {
        return factors.stream().filter(f -> f.dayKind() == kind && f.bandStartHour() == band).findFirst()
                .orElseThrow(() -> new AssertionError("No factor for " + kind + " at " + band));
    }
}
