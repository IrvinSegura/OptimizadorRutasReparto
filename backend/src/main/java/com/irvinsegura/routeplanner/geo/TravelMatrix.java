package com.irvinsegura.routeplanner.geo;

/**
 * Driving time and distance between every pair of points, indexed like the list of points that was asked for.
 * Plain arrays: the optimizer reads them millions of times per second.
 *
 * @param seconds {@code seconds[from][to]}
 * @param meters {@code meters[from][to]}
 */
public record TravelMatrix(long[][] seconds, long[][] meters) {

    public int size() {
        return seconds.length;
    }

    public long seconds(int from, int to) {
        return seconds[from][to];
    }

    public long meters(int from, int to) {
        return meters[from][to];
    }
}
