package com.irvinsegura.routeplanner.planning;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What planning needs to know about a plan on the street. Dispatch implements it, so the dependency keeps pointing
 * from dispatch to planning. The organization must be bound.
 */
public interface ExecutionSnapshotProvider {

    /**
     * Whether a driver already started a route of the published scenario: then it can no longer be withdrawn.
     */
    boolean hasStartedRoutes(UUID scenarioId);

    /**
     * {@link #hasStartedRoutes} for withdrawing or replacing the plan: it locks the scenario's routes until the
     * caller's transaction ends, so no driver starts one in between. Needs a read-write transaction.
     */
    boolean lockStartedRoutes(UUID scenarioId);

    /**
     * The orders on the scenario's routes that are not cancelled, including those added to a route after
     * publishing.
     */
    List<UUID> orderIdsOnRoutes(UUID scenarioId);

    /**
     * The vehicles that already went out on a route of the day, started or finished, under any plan: a new plan
     * cannot give them another route.
     */
    Set<UUID> vehiclesOnTheStreet(LocalDate date);
}
