package com.irvinsegura.routeplanner.planning.domain.model;

public enum ScenarioStatus {
    DRAFT,
    /** The optimizer is working on it. */
    SOLVING,
    /** The plan of the day: its orders are planned. */
    PUBLISHED,
    /**
     * Was the plan of the day until a newer plan replaced its routes still in the depot; the routes a driver had
     * already started go on under it.
     */
    REPLACED,
    ARCHIVED
}
