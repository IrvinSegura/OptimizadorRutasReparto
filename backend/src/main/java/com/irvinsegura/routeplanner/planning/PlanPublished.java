package com.irvinsegura.routeplanner.planning;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A plan became the plan of the day: its orders are planned and its routes are ready to dispatch.
 *
 * @param depotId the depot whose vehicles it routes; null for every depot
 */
public record PlanPublished(UUID organizationId, UUID scenarioId, LocalDate serviceDate, UUID depotId,
        List<UUID> orderIds) {

    public PlanPublished {
        orderIds = List.copyOf(orderIds);
    }
}
