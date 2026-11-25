package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;
import ai.timefold.solver.core.api.score.stream.uni.UniConstraintStream;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The rules of a good territory. Hard rules: a rep only visits on the days they work, never more stores in a day than
 * the limit, and a store visited twice a week is not visited twice on the same day. Soft rules, in meters: each rep's
 * day as compact as possible, the days even, the visits of a store spread over the week, and stores kept with the rep
 * and day they know.
 * <p>
 * Each visit counts on every day of the four-week cycle it takes place on: a weekly store weighs four times what a
 * store visited every four weeks does, as on the street.
 */
public class TerritoryConstraintProvider implements ConstraintProvider {

    public static final String REP_DAY_OFF = "rep-day-off";
    public static final String SAME_DAY_TWICE = "same-day-twice";
    public static final String DAY_OVERLOADED = "day-overloaded";
    public static final String COMPACT_DAYS = "compact-days";
    public static final String WORKLOAD_BALANCE = "workload-balance";
    public static final String VISIT_SPACING = "visit-spacing";
    public static final String KEEP_REP = "keep-rep";
    public static final String KEEP_DAY = "keep-day";
    public static final String NEAR_HOME = "near-home";

    /**
     * Per square minute of a rep's day: moving a 10-minute visit from a 200-minute day to a 150-minute one is worth
     * 8 km of compactness, i.e. 2 km on each of its four days.
     */
    static final long BALANCE_PER_SQUARE_MINUTE = 10;
    /** Per day two visits of a store are closer together than an even spread over the week. */
    static final long SPACING_PER_DAY = 2_000;
    /** Taking a store from its current rep: about 15 km of compactness for a weekly store over the cycle. */
    static final long KEEP_REP_METERS = 60_000;
    /** Moving a visit to another day: about 5 km of compactness for a weekly store over the cycle. */
    static final long KEEP_DAY_METERS = 20_000;
    /** A tenth of the straight-line distance from the rep's home counts, so reps keep the stores near them. */
    static final long NEAR_HOME_SHARE = 10;

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    @Override
    public Constraint[] defineConstraints(ConstraintFactory factory) {
        return new Constraint[] {
                repDayOff(factory),
                sameDayTwice(factory),
                dayOverloaded(factory),
                compactDays(factory),
                workloadBalance(factory),
                visitSpacing(factory),
                keepRep(factory),
                keepDay(factory),
                nearHome(factory)
        };
    }

    // H1. Visits on a day the rep does not work
    Constraint repDayOff(ConstraintFactory factory) {
        return factory.forEach(TerritoryVisit.class)
                .join(TerritoryPlace.class, Joiners.equal(TerritoryVisit::getPlace, Function.identity()))
                .filter((visit, place) -> !place.getRep().worksOn(visit.getSlot().day()))
                .penalize(HardSoftScore.ONE_HARD)
                .asConstraint(REP_DAY_OFF);
    }

    // H2. Two visits of the same store on the same weekday
    Constraint sameDayTwice(ConstraintFactory factory) {
        return factory.forEachUniquePair(TerritoryVisit.class, Joiners.equal(TerritoryVisit::getPlace))
                .filter((first, second) -> first.getSlot().day() == second.getSlot().day())
                .penalize(HardSoftScore.ONE_HARD)
                .asConstraint(SAME_DAY_TWICE);
    }

    // H3. Stores over the most a rep visits in a day
    Constraint dayOverloaded(ConstraintFactory factory) {
        return occurrences(factory)
                .groupBy(Occurrence::repDay, ConstraintCollectors.count())
                .join(TerritoryLimits.class)
                .filter((day, visits, limits) -> visits > limits.maxVisitsPerDay())
                .penalize(HardSoftScore.ONE_HARD, (day, visits, limits) -> visits - limits.maxVisitsPerDay())
                .asConstraint(DAY_OVERLOADED);
    }

    // S1. Meters from each store to the middle of the rep's stores that day: a compact day drives less
    Constraint compactDays(ConstraintFactory factory) {
        return occurrences(factory)
                .groupBy(Occurrence::repDay, ConstraintCollectors.toList(Occurrence::place))
                .penalize(HardSoftScore.ONE_SOFT, (day, places) -> spreadMeters(places))
                .asConstraint(COMPACT_DAYS);
    }

    // S2. The square of each rep's minutes of visits a day: the sum is least when the days are even
    Constraint workloadBalance(ConstraintFactory factory) {
        return occurrences(factory)
                .groupBy(Occurrence::repDay, ConstraintCollectors.sum((Occurrence occurrence) ->
                        (long) occurrence.place().getVisitMinutes()))
                .penalize(HardSoftScore.ofSoft(BALANCE_PER_SQUARE_MINUTE), (day, minutes) -> minutes * minutes)
                .asConstraint(WORKLOAD_BALANCE);
    }

    // S3. Visits of a store closer together than an even spread: twice a week is better Monday and Thursday
    Constraint visitSpacing(ConstraintFactory factory) {
        return factory.forEachUniquePair(TerritoryVisit.class, Joiners.equal(TerritoryVisit::getPlace))
                .filter((first, second) -> spacingShortfall(first, second) > 0)
                .penalize(HardSoftScore.ofSoft(SPACING_PER_DAY), TerritoryConstraintProvider::spacingShortfall)
                .asConstraint(VISIT_SPACING);
    }

    // S4. Stores taken from the rep who visits them now
    Constraint keepRep(ConstraintFactory factory) {
        return factory.forEach(TerritoryPlace.class)
                .filter(TerritoryPlace::isMovedFromItsRep)
                .penalize(HardSoftScore.ofSoft(KEEP_REP_METERS))
                .asConstraint(KEEP_REP);
    }

    // S5. Visits moved to another day
    Constraint keepDay(ConstraintFactory factory) {
        return factory.forEach(TerritoryVisit.class)
                .filter(TerritoryVisit::isMovedFromItsDay)
                .penalize(HardSoftScore.ofSoft(KEEP_DAY_METERS))
                .asConstraint(KEEP_DAY);
    }

    // S6. A tenth of each store's distance from its rep's home, so reps who start in different places split the map
    Constraint nearHome(ConstraintFactory factory) {
        return factory.forEach(TerritoryPlace.class)
                .filter(place -> place.getRep().hasHome())
                .penalize(HardSoftScore.ONE_SOFT, place -> place.metersFromRepHome() / NEAR_HOME_SHARE)
                .asConstraint(NEAR_HOME);
    }

    /** A rep on one day of the cycle, 0 to 27. */
    record RepDay(TerritoryRep rep, int cycleDay) {
    }

    /** A store's visit on one day of the cycle. */
    record Occurrence(RepDay repDay, TerritoryPlace place) {
    }

    record Placed(TerritoryVisit visit, TerritoryRep rep) {

        List<Occurrence> occurrences() {
            List<Occurrence> occurrences = new ArrayList<>();
            for (int day : visit.cycleDays()) {
                occurrences.add(new Occurrence(new RepDay(rep, day), visit.getPlace()));
            }
            return occurrences;
        }
    }

    // Every visit on every day of the cycle it takes place on, with the rep of its store
    private static UniConstraintStream<Occurrence> occurrences(ConstraintFactory factory) {
        return factory.forEach(TerritoryVisit.class)
                .join(TerritoryPlace.class, Joiners.equal(TerritoryVisit::getPlace, Function.identity()))
                .map((visit, place) -> new Placed(visit, place.getRep()))
                .flattenLast(Placed::occurrences);
    }

    /** Days two visits of a weekly store fall short of an even spread over six working days. */
    static long spacingShortfall(TerritoryVisit first, TerritoryVisit second) {
        TerritoryPlace place = first.getPlace();
        if (place.getFrequency() != VisitFrequency.WEEKLY || place.getVisitsPerWeek() < 2) {
            return 0;
        }
        int ideal = 6 / place.getVisitsPerWeek();
        int apart = Math.abs(first.getSlot().day().getValue() - second.getSlot().day().getValue());
        int gap = Math.min(apart, 7 - apart);
        return Math.max(0, ideal - gap);
    }

    /** Meters from each store to the middle of them all. */
    static long spreadMeters(List<TerritoryPlace> places) {
        if (places.size() < 2) {
            return 0;
        }
        double latitude = 0;
        double longitude = 0;
        for (TerritoryPlace place : places) {
            latitude += place.getLatitude();
            longitude += place.getLongitude();
        }
        latitude /= places.size();
        longitude /= places.size();
        double total = 0;
        for (TerritoryPlace place : places) {
            total += meters(place.getLatitude(), place.getLongitude(), latitude, longitude);
        }
        return Math.round(total);
    }

    /** Straight-line meters, flat-Earth: exact enough within a city and cheap enough for the solver. */
    static double meters(double latitude1, double longitude1, double latitude2, double longitude2) {
        double x = Math.toRadians(longitude2 - longitude1) * Math.cos(Math.toRadians((latitude1 + latitude2) / 2));
        double y = Math.toRadians(latitude2 - latitude1);
        return Math.sqrt(x * x + y * y) * EARTH_RADIUS_METERS;
    }
}
