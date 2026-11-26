package com.irvinsegura.routeplanner.sales.domain.model;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan.InvalidVisitPlanException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VisitPlanTest {

    // 2024-01-01 is a Monday of week 0
    private static final LocalDate WEEK_0_MONDAY = LocalDate.of(2024, 1, 1);

    @Test
    void weeksOfTheCycleRepeatEveryFourWeeks() {
        assertThat(VisitFrequency.cycleWeek(WEEK_0_MONDAY)).isZero();
        assertThat(VisitFrequency.cycleWeek(WEEK_0_MONDAY.plusDays(6))).isZero();
        assertThat(VisitFrequency.cycleWeek(WEEK_0_MONDAY.plusWeeks(1))).isEqualTo(1);
        assertThat(VisitFrequency.cycleWeek(WEEK_0_MONDAY.plusWeeks(4))).isZero();
        assertThat(VisitFrequency.cycleWeek(WEEK_0_MONDAY.minusWeeks(1))).isEqualTo(3);
    }

    @Test
    void aFortnightlyStoreOnWeekOneIsVisitedOnWeeksOneAndThree() {
        VisitPlan plan = plan(VisitFrequency.FORTNIGHTLY, 1).placed(UUID.randomUUID(), List.of(new Slot(1, MONDAY)));

        assertThat(plan.dueOn(WEEK_0_MONDAY)).isFalse();
        assertThat(plan.dueOn(WEEK_0_MONDAY.plusWeeks(1))).isTrue();
        assertThat(plan.dueOn(WEEK_0_MONDAY.plusWeeks(2))).isFalse();
        assertThat(plan.dueOn(WEEK_0_MONDAY.plusWeeks(3))).isTrue();
        assertThat(VisitFrequency.FORTNIGHTLY.cycleDays(new Slot(1, MONDAY))).containsExactly(7, 21);
    }

    @Test
    void aWeeklyStoreIsDueOnEachOfItsDays() {
        VisitPlan plan = plan(VisitFrequency.WEEKLY, 2)
                .placed(UUID.randomUUID(), List.of(new Slot(0, MONDAY), new Slot(0, THURSDAY)));

        assertThat(plan.dueOn(WEEK_0_MONDAY.plusWeeks(2))).isTrue();
        assertThat(plan.dueOn(WEEK_0_MONDAY.plusWeeks(2).plusDays(3))).isTrue();
        assertThat(plan.dueOn(WEEK_0_MONDAY.plusDays(1))).isFalse();
    }

    @Test
    void slotsFitOnlyTheStoresDaysAndWeeks() {
        VisitPlan plan = plan(VisitFrequency.FORTNIGHTLY, 1);

        assertThat(plan.fits(List.of(new Slot(1, MONDAY)))).isTrue();
        assertThat(plan.fits(List.of(new Slot(2, MONDAY)))).isFalse();
        assertThat(plan.fits(List.of(new Slot(0, TUESDAY)))).isFalse();
        assertThat(plan.fits(List.of())).isFalse();
    }

    @Test
    void onlyWeeklyStoresAreVisitedMoreThanOnceAWeek() {
        assertThat(plan(VisitFrequency.FOUR_WEEKLY, 3).visitsPerWeek()).isEqualTo(1);
        assertThatThrownBy(() -> new VisitPlan(UUID.randomUUID(), UUID.randomUUID(), VisitFrequency.WEEKLY, 3,
                Set.of(MONDAY, THURSDAY), 10, null, List.of()))
                .isInstanceOf(InvalidVisitPlanException.class);
    }

    @Test
    void slotsIndexTheDaysOfTheCycle() {
        assertThat(new Slot(2, THURSDAY).index()).isEqualTo(17);
        assertThat(Slot.ofIndex(17)).isEqualTo(new Slot(2, THURSDAY));
    }

    private static VisitPlan plan(VisitFrequency frequency, int visitsPerWeek) {
        return new VisitPlan(UUID.randomUUID(), UUID.randomUUID(), frequency, visitsPerWeek,
                Set.of(MONDAY, THURSDAY), 10, null, List.of());
    }
}
