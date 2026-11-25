package com.irvinsegura.routeplanner.analytics.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations.Proofs;
import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations.Suggestion;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LearnedLocationsTest {

    private static final GeoPoint PIN = new GeoPoint(25.68, -100.31);
    // About 200 m north of the pin: the loading dock on the next street
    private static final GeoPoint DOCK = new GeoPoint(25.6818, -100.31);

    @Test
    void proofsThatAgreeAwayFromThePinSuggestTheirSpot() {
        Suggestion suggestion = LearnedLocations.suggest(proofs(near(DOCK, 0), near(DOCK, 1), near(DOCK, -1),
                near(DOCK, 2), new GeoPoint(25.70, -100.33)), PIN).orElseThrow();

        assertThat(suggestion.suggested().distanceMetersTo(DOCK)).isLessThan(20);
        assertThat(suggestion.distanceMeters()).isCloseTo(200, within(20.0));
        // The proof recorded down the road does not count, nor drag the spot
        assertThat(suggestion.agreeing()).isEqualTo(4);
    }

    @Test
    void tooFewProofsOrProofsAtThePinSuggestNothing() {
        assertThat(LearnedLocations.suggest(proofs(DOCK, DOCK, DOCK), PIN)).isEmpty();
        assertThat(LearnedLocations.suggest(proofs(near(PIN, 1), near(PIN, 2), near(PIN, 3), near(PIN, -2)), PIN))
                .isEmpty();
        assertThat(LearnedLocations.suggest(proofs(DOCK, DOCK, DOCK, DOCK), null)).isEmpty();
    }

    @Test
    void proofsScatteredAroundTheBlockAgreeOnNothing() {
        assertThat(LearnedLocations.suggest(proofs(DOCK, new GeoPoint(25.6830, -100.3120),
                new GeoPoint(25.6790, -100.3080), new GeoPoint(25.6825, -100.3075)), PIN)).isEmpty();
    }

    @Test
    void aDismissedSpotStaysHiddenUntilTheProofsMove() {
        Suggestion suggestion = LearnedLocations.suggest(proofs(DOCK, DOCK, DOCK, DOCK), PIN).orElseThrow();

        assertThat(LearnedLocations.dismissed(suggestion, near(DOCK, 2))).isTrue();
        assertThat(LearnedLocations.dismissed(suggestion, PIN)).isFalse();
        assertThat(LearnedLocations.dismissed(suggestion, null)).isFalse();
    }

    // A few meters off, as phones are
    private static GeoPoint near(GeoPoint point, int steps) {
        return new GeoPoint(point.latitude() + steps * 0.00005, point.longitude() - steps * 0.00004);
    }

    private static Proofs proofs(GeoPoint... points) {
        return new Proofs(UUID.randomUUID(), List.of(points), LocalDate.of(2026, 11, 12));
    }
}
