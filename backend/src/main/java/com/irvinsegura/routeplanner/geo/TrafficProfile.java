package com.irvinsegura.routeplanner.geo;

import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * How much longer than the routing engine says the organization's trucks take to drive a leg, by kind of day and band
 * of the hour they leave, as learned from their GPS. A factor of 1.3 makes a 10-minute leg take 13. The routing engine
 * knows the streets but not the rush hour; this is what fills that gap.
 *
 * <p>Times of day are seconds since local midnight of the service date, as plans and routes count them.
 */
public final class TrafficProfile {

    /** Bands of the day, by the hour they start; each lasts until the next one starts. */
    public static final List<Integer> BAND_STARTS = List.of(0, 7, 9, 13, 16, 20);

    /** Neutral: every leg takes what the routing engine says. */
    public static final TrafficProfile NEUTRAL = new TrafficProfile(new EnumMap<>(DayKind.class));

    public enum DayKind {
        WEEKDAY,
        SATURDAY,
        SUNDAY;

        public static DayKind of(DayOfWeek day) {
            return switch (day) {
                case SATURDAY -> SATURDAY;
                case SUNDAY -> SUNDAY;
                default -> WEEKDAY;
            };
        }
    }

    /**
     * @param bandStartHour one of {@link #BAND_STARTS}
     * @param samples legs it was learned from; 0 when the band had too few and borrows the factor of its whole day
     */
    public record Factor(DayKind dayKind, int bandStartHour, double factor, int samples) {
    }

    private final Map<DayKind, double[]> hourly;

    private TrafficProfile(Map<DayKind, double[]> hourly) {
        this.hourly = hourly;
    }

    /** The profile the factors make; bands left out stay at 1. */
    public static TrafficProfile of(List<Factor> factors) {
        Map<DayKind, double[]> hourly = new EnumMap<>(DayKind.class);
        for (Factor factor : factors) {
            double[] hours = hourly.computeIfAbsent(factor.dayKind(), kind -> neutralDay());
            for (int hour = factor.bandStartHour(); hour < bandEnd(factor.bandStartHour()); hour++) {
                hours[hour] = factor.factor();
            }
        }
        return new TrafficProfile(hourly);
    }

    /** The factor of each hour of that kind of day, 24 of them. A copy: callers keep it for a whole plan. */
    public double[] hourly(DayOfWeek day) {
        double[] hours = hourly.get(DayKind.of(day));
        return hours == null ? neutralDay() : hours.clone();
    }

    public boolean neutral() {
        return hourly.values().stream().allMatch(hours -> Arrays.stream(hours).allMatch(factor -> factor == 1.0));
    }

    /**
     * A leg's driving time when leaving at that time of day.
     *
     * @param hourly as {@link #hourly(DayOfWeek)} gives it; null drives at the engine's times
     * @param departureSecondOfDay may run past midnight, which wraps to the early hours
     */
    public static long scaled(long seconds, double[] hourly, long departureSecondOfDay) {
        if (hourly == null) {
            return seconds;
        }
        int hour = (int) Math.floorMod(Math.floorDiv(departureSecondOfDay, 3600), 24);
        return Math.round(seconds * hourly[hour]);
    }

    /** The hour the band ends, exclusive. */
    public static int bandEnd(int bandStartHour) {
        int index = BAND_STARTS.indexOf(bandStartHour);
        if (index < 0) {
            throw new IllegalArgumentException("Not a band start: " + bandStartHour);
        }
        return index + 1 < BAND_STARTS.size() ? BAND_STARTS.get(index + 1) : 24;
    }

    /** The band an hour of the day falls in, by the hour it starts. */
    public static int bandOf(int hour) {
        int start = BAND_STARTS.getFirst();
        for (int candidate : BAND_STARTS) {
            if (candidate <= hour) {
                start = candidate;
            }
        }
        return start;
    }

    private static double[] neutralDay() {
        double[] hours = new double[24];
        Arrays.fill(hours, 1.0);
        return hours;
    }
}
