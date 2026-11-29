package com.irvinsegura.routeplanner.planning;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A published plan was withdrawn, or replaced by a newer one: its routes no driver started go away, and the orders
 * on them are pending again unless the newer plan has them.
 */
public record PlanWithdrawn(UUID organizationId, UUID scenarioId, LocalDate serviceDate) {
}
