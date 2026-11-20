package com.irvinsegura.routeplanner.analytics.domain.model;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfile.DayKind;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Traffic learned from how long the legs really took against what the routing engine said, by kind of day and band of
 * the hour the truck left. And the proof that it helps: arrival estimates of past routes replayed from their start,
 * with and without the factors learned before them.
 */
public final class TrafficLearning {

    /** Fewer legs than this in a band say little; the band borrows its whole day's factor. */
    public static final int MIN_SAMPLES = 20;
    /** Days of legs factors are learned from. */
    public static final int LEARN_DAYS = 56;
    /** The most recent days, held out to test factors learned from the days before them. */
    public static final int TEST_DAYS = 14;

    // Short legs are mostly parking and traffic lights; they say little about the traffic
    static final int SHORTEST_LEG_SECONDS = 120;
    // A leg 4 times its estimate hid a break or an errand; one far shorter, a bad estimate
    static final double LOWEST_RATIO = 0.33;
    static final double HIGHEST_RATIO = 4.0;
    static final double LOWEST_FACTOR = 0.6;
    static final double HIGHEST_FACTOR = 3.0;

    private TrafficLearning() {
    }

    /**
     * A leg the truck drove: from where it was (the depot or the previous stop) to a stop it reached.
     *
     * @param estimatedSeconds what the routing engine says, with no traffic
     * @param serviceSeconds what the plan gave the stop it reached
     */
    public record LegObservation(UUID stopId, UUID routeId, LocalDate serviceDate, Instant departedAt,
            Instant arrivedAt, int estimatedSeconds, int actualSeconds, int serviceSeconds) {
    }

    /**
     * Average errors are in seconds, either way.
     *
     * @param legErrorBefore a leg's real time against the routing engine's
     * @param legErrorAfter against the engine's with the factors
     * @param etaErrorBefore each reached stop's arrival against the estimate replayed from the route's start, as the
     *     first estimate is made
     * @param etaErrorAfter the same with the factors
     */
    public record Backtest(LocalDate trainedFrom, LocalDate trainedTo, LocalDate testedFrom, LocalDate testedTo,
            int routes, int legs, double legErrorBefore, double legErrorAfter, int stops, double etaErrorBefore,
            double etaErrorAfter) {
    }

    /**
     * The factor of each kind of day and band that had any usable leg: its real time over the engine's, from
     * {@link #MIN_SAMPLES} legs on; with fewer, the factor of its whole day (samples 0), if that day has enough.
     */
    public static List<Factor> learn(List<LegObservation> legs, ZoneId zone) {
        Map<DayKind, Map<Integer, Sum>> byBand = new EnumMap<>(DayKind.class);
        Map<DayKind, Sum> byDay = new EnumMap<>(DayKind.class);
        for (LegObservation leg : legs) {
            if (!usable(leg)) {
                continue;
            }
            ZonedDateTime left = leg.departedAt().atZone(zone);
            DayKind kind = DayKind.of(left.getDayOfWeek());
            int band = TrafficProfile.bandOf(left.getHour());
            byBand.computeIfAbsent(kind, k -> new TreeMap<>()).computeIfAbsent(band, b -> new Sum()).add(leg);
            byDay.computeIfAbsent(kind, k -> new Sum()).add(leg);
        }
        List<Factor> factors = new ArrayList<>();
        for (Map.Entry<DayKind, Map<Integer, Sum>> day : byBand.entrySet()) {
            Sum whole = byDay.get(day.getKey());
            for (int band : TrafficProfile.BAND_STARTS) {
                Sum sum = day.getValue().get(band);
                if (sum != null && sum.count >= MIN_SAMPLES) {
                    factors.add(new Factor(day.getKey(), band, sum.factor(), sum.count));
                } else if (sum != null && whole.count >= MIN_SAMPLES) {
                    factors.add(new Factor(day.getKey(), band, whole.factor(), 0));
                }
            }
        }
        return factors;
    }

    /**
     * Learns from the legs before the last {@link #TEST_DAYS} days of the period and replays those last days with and
     * without what it learned. Empty without legs on either side.
     *
     * @param legs every leg of the period, {@code to} being its last day
     */
    public static Optional<Backtest> backtest(List<LegObservation> legs, LocalDate from, LocalDate to, ZoneId zone) {
        LocalDate testedFrom = to.minusDays(TEST_DAYS - 1L);
        List<LegObservation> training = legs.stream().filter(leg -> leg.serviceDate().isBefore(testedFrom)).toList();
        List<LegObservation> testing = legs.stream().filter(leg -> !leg.serviceDate().isBefore(testedFrom)).toList();
        List<Factor> factors = learn(training, zone);
        if (factors.isEmpty() || testing.isEmpty()) {
            return Optional.empty();
        }
        TrafficProfile profile = TrafficProfile.of(factors);

        double legBefore = 0;
        double legAfter = 0;
        int legCount = 0;
        for (LegObservation leg : testing) {
            if (!usable(leg)) {
                continue;
            }
            legBefore += Math.abs(leg.actualSeconds() - leg.estimatedSeconds());
            legAfter += Math.abs(leg.actualSeconds() - scaled(leg.estimatedSeconds(), leg.departedAt(), profile, zone));
            legCount++;
        }

        // Each route as its first estimate sees it: from the real start, the engine's legs and the planned service
        double etaBefore = 0;
        double etaAfter = 0;
        int stops = 0;
        Map<UUID, List<LegObservation>> routes = testing.stream()
                .collect(Collectors.groupingBy(LegObservation::routeId));
        for (List<LegObservation> route : routes.values()) {
            List<LegObservation> ordered = route.stream().sorted(Comparator.comparing(LegObservation::arrivedAt))
                    .toList();
            Instant before = ordered.getFirst().departedAt();
            Instant after = before;
            for (LegObservation leg : ordered) {
                Instant arrivesBefore = before.plusSeconds(leg.estimatedSeconds());
                Instant arrivesAfter = after.plusSeconds(scaled(leg.estimatedSeconds(), after, profile, zone));
                etaBefore += Math.abs(leg.arrivedAt().getEpochSecond() - arrivesBefore.getEpochSecond());
                etaAfter += Math.abs(leg.arrivedAt().getEpochSecond() - arrivesAfter.getEpochSecond());
                stops++;
                before = arrivesBefore.plusSeconds(leg.serviceSeconds());
                after = arrivesAfter.plusSeconds(leg.serviceSeconds());
            }
        }
        LocalDate trainedTo = testedFrom.minusDays(1);
        return Optional.of(new Backtest(from, trainedTo, testedFrom, to, routes.size(), legCount,
                legCount == 0 ? 0 : legBefore / legCount, legCount == 0 ? 0 : legAfter / legCount, stops,
                etaBefore / stops, etaAfter / stops));
    }

    static boolean usable(LegObservation leg) {
        if (leg.estimatedSeconds() < SHORTEST_LEG_SECONDS) {
            return false;
        }
        double ratio = (double) leg.actualSeconds() / leg.estimatedSeconds();
        return ratio >= LOWEST_RATIO && ratio <= HIGHEST_RATIO;
    }

    private static long scaled(long seconds, Instant departure, TrafficProfile profile, ZoneId zone) {
        ZonedDateTime left = departure.atZone(zone);
        return TrafficProfile.scaled(seconds, profile.hourly(left.getDayOfWeek()), left.toLocalTime().toSecondOfDay());
    }

    // Real time over the engine's, on the totals: long legs weigh more, as they do on a route
    private static final class Sum {

        private long actual;
        private long estimated;
        private int count;

        void add(LegObservation leg) {
            actual += leg.actualSeconds();
            estimated += leg.estimatedSeconds();
            count++;
        }

        double factor() {
            double factor = Math.clamp((double) actual / estimated, LOWEST_FACTOR, HIGHEST_FACTOR);
            return Math.round(factor * 100) / 100.0;
        }
    }
}
