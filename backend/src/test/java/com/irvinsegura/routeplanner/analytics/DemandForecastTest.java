package com.irvinsegura.routeplanner.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Accuracy;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Confidence;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.DayDemand;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Forecast;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.History;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Method;
import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DemandForecastTest {

    // A Monday
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    @Test
    void aStoreThatOrdersEveryMondayIsExpectedOnMondayWithTheAverage() {
        List<DayDemand> days = new ArrayList<>();
        for (int week = 1; week <= 10; week++) {
            days.add(day(MONDAY.minusWeeks(week), week % 2 == 0 ? 10 : 14));
        }
        History store = history(days);

        Forecast monday = DemandForecast.forecast(store, MONDAY).orElseThrow();
        assertThat(monday.method()).isEqualTo(Method.WEEKDAY);
        assertThat(monday.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(monday.quantities()).containsExactly(12L);
        assertThat(monday.weeksSeen()).isEqualTo(8);
        assertThat(monday.weeksOrdered()).isEqualTo(8);
        // On its other days it orders nothing, even a week after its last order
        assertThat(DemandForecast.forecast(store, MONDAY.plusDays(1))).isEmpty();
        assertThat(DemandForecast.forecast(store, MONDAY.plusDays(5))).isEmpty();
    }

    @Test
    void aStoreThatOrdersEveryOtherMondayIsOnlyExpectedOnItsWeeks() {
        List<DayDemand> days = new ArrayList<>();
        for (int week = 2; week <= 10; week += 2) {
            days.add(day(MONDAY.minusWeeks(week), 30));
        }
        History store = history(days);

        Forecast itsWeek = DemandForecast.forecast(store, MONDAY).orElseThrow();
        assertThat(itsWeek.method()).isEqualTo(Method.WEEKDAY);
        assertThat(itsWeek.cadenceWeeks()).isEqualTo(2);
        assertThat(itsWeek.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(itsWeek.quantities()).containsExactly(30L);
        // Not the Monday after, and Croston does not step in on other days either
        assertThat(DemandForecast.forecast(store, MONDAY.plusWeeks(1))).isEmpty();
        assertThat(DemandForecast.forecast(store, MONDAY.plusDays(3))).isEmpty();
    }

    @Test
    void mondaysThatExplainLittleOfTheOrdersAreNoHabit() {
        // Four of the last eight Mondays, but most orders fall on other days, scattered
        List<DayDemand> days = new ArrayList<>();
        for (int week = 1; week <= 8; week += 2) {
            days.add(day(MONDAY.minusWeeks(week), 10));
        }
        for (int extra = 0; extra < 8; extra++) {
            days.add(day(MONDAY.minusDays(2 + 6L * extra + extra % 3), 10));
        }
        Optional<Forecast> monday = DemandForecast.forecast(history(days), MONDAY);
        assertThat(monday.map(Forecast::method)).isNotEqualTo(Optional.of(Method.WEEKDAY));
    }

    @Test
    void aHabitOfFewerThanHalfTheWeeksIsNoHabit() {
        // Three of the last eight Mondays, and nothing else regular
        History store = history(List.of(day(MONDAY.minusWeeks(1), 5), day(MONDAY.minusWeeks(4), 5),
                day(MONDAY.minusWeeks(8), 5)));
        Optional<Forecast> forecast = DemandForecast.forecast(store, MONDAY);
        // Croston reads it instead: about every four weeks, and the last was a week ago
        assertThat(forecast).isEmpty();
    }

    @Test
    void aStoreThatOrdersEveryNineDaysIsExpectedOnceNineDaysHavePassed() {
        LocalDate last = MONDAY.minusDays(9);
        List<DayDemand> days = new ArrayList<>();
        for (int order = 6; order >= 0; order--) {
            days.add(day(last.minusDays(9L * order), order % 2 == 0 ? 20 : 30));
        }
        History store = history(days);

        Forecast due = DemandForecast.forecast(store, MONDAY).orElseThrow();
        assertThat(due.method()).isEqualTo(Method.INTERMITTENT);
        assertThat(due.confidence()).isEqualTo(Confidence.LOW);
        assertThat(due.intervalDays()).isEqualTo(9.0);
        assertThat(due.quantities().getFirst()).isBetween(20L, 30L);
        assertThat(due.lastOrder()).isEqualTo(last);
        // Too soon after the last order, and not every day after it was due either
        assertThat(DemandForecast.forecast(store, last.plusDays(4))).isEmpty();
        assertThat(DemandForecast.forecast(store, last.plusDays(10))).isEmpty();
        // It skipped one: expected once more after a second interval, with less confidence; then no longer
        assertThat(DemandForecast.forecast(store, last.plusDays(18)).orElseThrow().confidence())
                .isEqualTo(Confidence.LOW);
        assertThat(DemandForecast.forecast(store, last.plusDays(27))).isEmpty();
    }

    @Test
    void twoOrdersSayTooLittle() {
        History store = history(List.of(day(MONDAY.minusDays(14), 5), day(MONDAY.minusDays(7), 5)));
        assertThat(DemandForecast.forecast(store, MONDAY)).isEmpty();
    }

    @Test
    void ordersOlderThanTheWindowAreForgotten() {
        List<DayDemand> days = new ArrayList<>();
        for (int week = 13; week <= 20; week++) {
            days.add(day(MONDAY.minusWeeks(week), 10));
        }
        assertThat(DemandForecast.forecast(history(days), MONDAY)).isEmpty();
    }

    @Test
    void nobodyIsExpectedOnADayNobodyOrders() {
        LocalDate sunday = MONDAY.minusDays(1);
        // Orders every 6 days would fall due on a Sunday, but nobody ever orders on Sundays
        List<DayDemand> days = new ArrayList<>();
        LocalDate date = sunday.minusDays(6);
        for (int order = 0; order < 6; order++) {
            if (date.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
                days.add(day(date, 8));
            }
            date = date.minusDays(6);
        }
        History store = history(days.reversed());
        assertThat(DemandForecast.forecast(store, sunday)).isPresent();
        assertThat(DemandForecast.forecastAll(List.of(store), sunday)).isEmpty();
        // It is expected on the next day anyone orders instead
        assertThat(DemandForecast.forecastAll(List.of(store), MONDAY)).hasSize(1);
    }

    @Test
    void ordersOfTheSameDayAddUp() {
        List<DayDemand> days = DemandForecast.byDay(List.of(
                new AbstractMap.SimpleImmutableEntry<>(MONDAY, List.of(3L, 100L)),
                new AbstractMap.SimpleImmutableEntry<>(MONDAY.minusDays(1), List.of(1L, 1L)),
                new AbstractMap.SimpleImmutableEntry<>(MONDAY, List.of(2L, 50L))), 2);
        assertThat(days).extracting(DayDemand::date).containsExactly(MONDAY.minusDays(1), MONDAY);
        assertThat(days.getLast().quantities()).containsExactly(5L, 150L);
    }

    @Test
    void theBacktestComparesEachDayWithWhatWasOrdered() {
        // Every Monday 10; the last Monday it ordered 14
        List<DayDemand> days = new ArrayList<>();
        for (int week = 1; week <= 10; week++) {
            days.add(day(MONDAY.minusWeeks(week), week == 1 ? 14 : 10));
        }
        History store = history(days.reversed());
        Accuracy accuracy = DemandForecast.backtest(List.of(store), MONDAY.minusWeeks(2), MONDAY.minusDays(1), 0);

        assertThat(accuracy.suggested()).isEqualTo(2);
        assertThat(accuracy.ordered()).isEqualTo(2);
        assertThat(accuracy.hits()).isEqualTo(2);
        assertThat(accuracy.precision()).isEqualTo(1.0);
        assertThat(accuracy.recall()).isEqualTo(1.0);
        // Expected 10 twice, got 10 and 14: 4 off out of 24
        assertThat(accuracy.wape()).isEqualTo(4 / 24.0);
        assertThat(accuracy.naiveWape()).isEqualTo(4 / 24.0);
    }

    private static DayDemand day(LocalDate date, long quantity) {
        return new DayDemand(date, new long[] {quantity});
    }

    private static History history(List<DayDemand> days) {
        List<DayDemand> sorted = new ArrayList<>(days);
        sorted.sort(java.util.Comparator.comparing(DayDemand::date));
        return new History(UUID.randomUUID(), UUID.randomUUID(), sorted);
    }
}
