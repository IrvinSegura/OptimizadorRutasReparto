package com.irvinsegura.routeplanner.geo.domain.model;

/**
 * One cached trip between two places, identified by their rounded coordinates.
 */
public record Leg(String fromKey, String toKey, long seconds, long meters) {
}
