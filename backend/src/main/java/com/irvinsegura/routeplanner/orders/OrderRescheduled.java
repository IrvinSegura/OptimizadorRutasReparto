package com.irvinsegura.routeplanner.orders;

import java.time.LocalDate;
import java.util.UUID;

/**
 * An order moved to another day: plans of the old day should drop it.
 */
public record OrderRescheduled(UUID organizationId, UUID orderId, LocalDate from, LocalDate to) {
}
