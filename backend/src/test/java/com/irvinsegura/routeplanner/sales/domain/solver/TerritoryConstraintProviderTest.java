package com.irvinsegura.routeplanner.sales.domain.solver;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import ai.timefold.solver.core.api.score.stream.test.ConstraintVerifier;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Each territory rule on its own; penalties are counted before each rule's weight. */
class TerritoryConstraintProviderTest {

    private static final TerritoryRep ANA = new TerritoryRep("ana", EnumSet.range(MONDAY, FRIDAY), Double.NaN,
            Double.NaN);
    private static final TerritoryRep LUIS = new TerritoryRep("luis", EnumSet.range(MONDAY, SATURDAY), 19.40,
            -99.10);

    private final ConstraintVerifier<TerritoryConstraintProvider, TerritorySolution> verifier =
            ConstraintVerifier.build(new TerritoryConstraintProvider(), TerritorySolution.class,
                    TerritoryPlace.class, TerritoryVisit.class);

    @Test
    void aVisitOnADayTheRepDoesNotWorkIsHard() {
        TerritoryPlace place = place("a", VisitFrequency.WEEKLY, 1, ANA, null);
        TerritoryVisit saturday = visit(place, new Slot(0, SATURDAY), null);
        TerritoryVisit monday = visit(place("b", VisitFrequency.WEEKLY, 1, ANA, null), new Slot(0, MONDAY), null);

        verifier.verifyThat(TerritoryConstraintProvider::repDayOff)
                .given(place, monday.getPlace(), saturday, monday)
                .penalizesBy(1);
    }

    @Test
    void aStoreVisitedTwiceAWeekIsNotVisitedTwiceOnTheSameDay() {
        TerritoryPlace place = place("a", VisitFrequency.WEEKLY, 2, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::sameDayTwice)
                .given(place, visit(place, new Slot(0, MONDAY), null), visit(place, new Slot(0, MONDAY), null))
                .penalizesBy(1);
        verifier.verifyThat(TerritoryConstraintProvider::sameDayTwice)
                .given(place, visit(place, new Slot(0, MONDAY), null), visit(place, new Slot(0, THURSDAY), null))
                .hasNoImpact();
    }

    @Test
    void aWeeklyStoreFillsTheDayOnEveryWeekOfTheCycle() {
        // Limit 1: two weekly stores on Monday are one over on each of the four Mondays; a fortnightly one on week 1
        // only adds to Mondays 1 and 3
        TerritoryPlace first = place("a", VisitFrequency.WEEKLY, 1, ANA, null);
        TerritoryPlace second = place("b", VisitFrequency.WEEKLY, 1, ANA, null);
        TerritoryPlace third = place("c", VisitFrequency.FORTNIGHTLY, 1, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::dayOverloaded)
                .given(new TerritoryLimits(1), first, second, third, visit(first, new Slot(0, MONDAY), null),
                        visit(second, new Slot(0, MONDAY), null), visit(third, new Slot(1, MONDAY), null))
                .penalizesBy(4 + 2);
    }

    @Test
    void storesOfOtherRepsOrDaysDoNotShareADay() {
        TerritoryPlace first = place("a", VisitFrequency.WEEKLY, 1, ANA, null);
        TerritoryPlace second = place("b", VisitFrequency.WEEKLY, 1, LUIS, null);
        TerritoryPlace third = place("c", VisitFrequency.WEEKLY, 1, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::dayOverloaded)
                .given(new TerritoryLimits(1), first, second, third, visit(first, new Slot(0, MONDAY), null),
                        visit(second, new Slot(0, MONDAY), null), visit(third, new Slot(0, TUESDAY), null))
                .hasNoImpact();
    }

    @Test
    void aDayIsAsCompactAsItsStoresAreCloseToTheirMiddle() {
        // 0.01° of latitude apart, about 1.1 km: each is 556 m from the middle, on each of the four Mondays
        TerritoryPlace north = place("n", 19.41, -99.10, VisitFrequency.WEEKLY, 1, ANA, null);
        TerritoryPlace south = place("s", 19.40, -99.10, VisitFrequency.WEEKLY, 1, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::compactDays)
                .given(north, south, visit(north, new Slot(0, MONDAY), null),
                        visit(south, new Slot(0, MONDAY), null))
                .penalizesBy(4 * 1112);
    }

    @Test
    void evenDaysWeighLessThanAFullOneAndAnEmptyOne() {
        TerritoryPlace first = place("a", VisitFrequency.FOUR_WEEKLY, 1, ANA, null);
        TerritoryPlace second = place("b", VisitFrequency.FOUR_WEEKLY, 1, ANA, null);

        // 10 + 10 minutes on one day: 400; on two: 100 + 100
        verifier.verifyThat(TerritoryConstraintProvider::workloadBalance)
                .given(first, second, visit(first, new Slot(0, MONDAY), null),
                        visit(second, new Slot(0, MONDAY), null))
                .penalizesBy(400);
        verifier.verifyThat(TerritoryConstraintProvider::workloadBalance)
                .given(first, second, visit(first, new Slot(0, MONDAY), null),
                        visit(second, new Slot(0, TUESDAY), null))
                .penalizesBy(200);
    }

    @Test
    void twiceAWeekIsBestThreeDaysApart() {
        TerritoryPlace place = place("a", VisitFrequency.WEEKLY, 2, ANA, null);

        // Monday and Tuesday: one day apart, two short of three
        verifier.verifyThat(TerritoryConstraintProvider::visitSpacing)
                .given(place, visit(place, new Slot(0, MONDAY), null), visit(place, new Slot(0, TUESDAY), null))
                .penalizesBy(2);
        verifier.verifyThat(TerritoryConstraintProvider::visitSpacing)
                .given(place, visit(place, new Slot(0, MONDAY), null), visit(place, new Slot(0, THURSDAY), null))
                .hasNoImpact();
        // Saturday to Monday is two days over the weekend
        verifier.verifyThat(TerritoryConstraintProvider::visitSpacing)
                .given(place, visit(place, new Slot(0, SATURDAY), null), visit(place, new Slot(0, MONDAY), null))
                .penalizesBy(1);
    }

    @Test
    void movingAStoreToAnotherRepOrDayCosts() {
        TerritoryPlace kept = place("a", VisitFrequency.WEEKLY, 1, ANA, "ana");
        TerritoryPlace moved = place("b", VisitFrequency.WEEKLY, 1, ANA, "luis");
        TerritoryPlace fresh = place("c", VisitFrequency.WEEKLY, 1, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::keepRep)
                .given(kept, moved, fresh)
                .penalizesBy(1);
        verifier.verifyThat(TerritoryConstraintProvider::keepDay)
                .given(kept, visit(kept, new Slot(0, MONDAY), new Slot(0, MONDAY)),
                        visit(moved, new Slot(0, WEDNESDAY), new Slot(0, MONDAY)),
                        visit(fresh, new Slot(0, WEDNESDAY), null))
                .penalizesBy(1);
    }

    @Test
    void storesFarFromTheRepsHomeCostATenthOfTheDistance() {
        // 0.01° north of Luis's home: 1112 m
        TerritoryPlace near = place("a", 19.41, -99.10, VisitFrequency.WEEKLY, 1, LUIS, null);
        TerritoryPlace homeless = place("b", 19.41, -99.10, VisitFrequency.WEEKLY, 1, ANA, null);

        verifier.verifyThat(TerritoryConstraintProvider::nearHome)
                .given(near, homeless)
                .penalizesBy(111);
    }

    @Test
    void metersAreFlatEarthWithinACity() {
        assertThat(TerritoryConstraintProvider.meters(19.40, -99.10, 19.41, -99.10)).isBetween(1110.0, 1113.0);
        // A degree of longitude is shorter away from the equator
        assertThat(TerritoryConstraintProvider.meters(19.40, -99.10, 19.40, -99.09)).isBetween(1045.0, 1050.0);
    }

    private static TerritoryPlace place(String id, VisitFrequency frequency, int visitsPerWeek, TerritoryRep rep,
            String currentRep) {
        return place(id, 19.40, -99.10, frequency, visitsPerWeek, rep, currentRep);
    }

    private static TerritoryPlace place(String id, double latitude, double longitude, VisitFrequency frequency,
            int visitsPerWeek, TerritoryRep rep, String currentRep) {
        TerritoryPlace place = new TerritoryPlace(id, latitude, longitude, 10, frequency, visitsPerWeek, currentRep,
                List.of(ANA, LUIS));
        place.setRep(rep);
        return place;
    }

    private static int visits;

    private static TerritoryVisit visit(TerritoryPlace place, Slot slot, Slot current) {
        List<Slot> allowed = place.getFrequency().slots(EnumSet.range(MONDAY, SATURDAY));
        TerritoryVisit visit = new TerritoryVisit(place.getId() + "-" + visits++, place, allowed, current);
        visit.setSlot(slot);
        return visit;
    }
}
