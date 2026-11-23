package com.irvinsegura.routeplanner.geo.domain.model;

/**
 * Time and distance from each source to each destination: {@code seconds[source][destination]}.
 */
public record LegTable(long[][] seconds, long[][] meters) {
}
