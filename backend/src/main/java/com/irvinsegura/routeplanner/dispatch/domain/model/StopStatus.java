package com.irvinsegura.routeplanner.dispatch.domain.model;

public enum StopStatus {
    PENDING,
    ARRIVED,
    DELIVERED,
    PARTIALLY_DELIVERED,
    FAILED,
    /** Left for later in the day; still to be visited. */
    SKIPPED,
    /** Taken off the route by the dispatcher. */
    CANCELLED;

    /** Still to be visited. */
    public boolean isOpen() {
        return this == PENDING || this == ARRIVED || this == SKIPPED;
    }
}
