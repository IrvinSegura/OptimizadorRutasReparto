package com.irvinsegura.routeplanner.planning.domain.solver;

/**
 * Driving time and distance between the places of a plan, by index: depots first, then each visit's location. Plain
 * arrays, since the solver reads them millions of times per second. With traffic, a leg takes longer or shorter by
 * the hour it starts.
 */
public final class TravelTimes {

    private final long[][] seconds;
    private final long[][] meters;
    // The factor of each hour of the plan's day; null drives at the routing engine's times
    private final double[] hourlyTraffic;

    public TravelTimes(long[][] seconds, long[][] meters) {
        this(seconds, meters, null);
    }

    /**
     * @param hourlyTraffic 24 factors, one per hour of the plan's day; null for none
     */
    public TravelTimes(long[][] seconds, long[][] meters, double[] hourlyTraffic) {
        if (seconds.length != meters.length) {
            throw new IllegalArgumentException("Seconds and meters must cover the same places");
        }
        if (hourlyTraffic != null && hourlyTraffic.length != 24) {
            throw new IllegalArgumentException("One traffic factor per hour");
        }
        this.seconds = seconds;
        this.meters = meters;
        this.hourlyTraffic = hourlyTraffic;
    }

    /** Without traffic: for totals not tied to a time of day. */
    public long seconds(int from, int to) {
        return seconds[from][to];
    }

    /** Leaving at that time of day, in seconds since local midnight. */
    public long seconds(int from, int to, long departure) {
        long base = seconds[from][to];
        if (hourlyTraffic == null) {
            return base;
        }
        int hour = (int) Math.floorMod(Math.floorDiv(departure, 3600), 24);
        return Math.round(base * hourlyTraffic[hour]);
    }

    public long meters(int from, int to) {
        return meters[from][to];
    }

    public int size() {
        return seconds.length;
    }
}
