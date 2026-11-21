package com.irvinsegura.routeplanner.dispatch.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The driver's check of the truck before a route, once per route.
 *
 * @param failed the items that were not right; empty when everything was
 */
public record VehicleCheck(UUID id, UUID routeId, UUID vehicleId, List<CheckItem> failed, String notes,
        Instant recordedAt) {

    public static final int MAX_NOTES = 500;

    public VehicleCheck {
        failed = failed == null ? List.of() : List.copyOf(new java.util.LinkedHashSet<>(failed));
        notes = notes == null || notes.isBlank() ? null : notes.strip();
        if (notes != null && notes.length() > MAX_NOTES) {
            throw new InvalidDispatchException("The check's notes are up to %d characters".formatted(MAX_NOTES));
        }
    }

    public boolean allRight() {
        return failed.isEmpty();
    }
}
