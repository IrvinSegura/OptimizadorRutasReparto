package com.irvinsegura.routeplanner.analytics.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Learned;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Suggestion;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServiceTimesTest {

    @Test
    void enoughVisitsThatTakeNoticeablyLongerSuggestTheirMedianInWholeMinutes() {
        Suggestion suggestion = ServiceTimes.suggest(learned(8, 17 * 60 + 20), 600).orElseThrow();

        assertThat(suggestion.suggestedSeconds()).isEqualTo(17 * 60);
        assertThat(suggestion.differenceSeconds()).isEqualTo(7 * 60);
        // Shorter works the same way
        assertThat(ServiceTimes.suggest(learned(8, 4 * 60), 15 * 60)).get()
                .extracting(Suggestion::suggestedSeconds).isEqualTo(4 * 60);
    }

    @Test
    void fewVisitsOrASmallDifferenceSuggestNothing() {
        assertThat(ServiceTimes.suggest(learned(4, 30 * 60), 600)).isEmpty();
        // One minute more is less than two minutes
        assertThat(ServiceTimes.suggest(learned(8, 11 * 60), 600)).isEmpty();
        // Four minutes on a 30-minute stop is less than a fifth
        assertThat(ServiceTimes.suggest(learned(8, 34 * 60), 30 * 60)).isEmpty();
        assertThat(ServiceTimes.suggest(learned(8, 37 * 60), 30 * 60)).isPresent();
    }

    @Test
    void aVeryQuickPlaceStillTakesAMinute() {
        assertThat(ServiceTimes.suggest(learned(8, 20), 5 * 60)).get()
                .extracting(Suggestion::suggestedSeconds).isEqualTo(60);
    }

    @Test
    void aDismissedSuggestionStaysHiddenUntilTheVisitsMoveAway() {
        Suggestion suggestion = ServiceTimes.suggest(learned(8, 20 * 60), 600).orElseThrow();

        assertThat(ServiceTimes.dismissed(suggestion, null)).isFalse();
        assertThat(ServiceTimes.dismissed(suggestion, 19 * 60)).isTrue();
        assertThat(ServiceTimes.dismissed(suggestion, 17 * 60)).isFalse();
    }

    private static Learned learned(int visits, double medianSeconds) {
        return new Learned(UUID.randomUUID(), "C-1", "Tienda", visits, medianSeconds, medianSeconds * 0.8,
                medianSeconds * 1.2, LocalDate.of(2026, 11, 12));
    }
}
