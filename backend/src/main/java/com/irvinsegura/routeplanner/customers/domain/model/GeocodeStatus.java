package com.irvinsegura.routeplanner.customers.domain.model;

/**
 * Whether a location's point can be trusted for deliveries.
 */
public enum GeocodeStatus {
    /** Typed with coordinates, placed on the map by a person, or geocoded precisely. */
    CONFIRMED,
    /** No point yet, or an imprecise one a person should check on the map. */
    NEEDS_REVIEW
}
