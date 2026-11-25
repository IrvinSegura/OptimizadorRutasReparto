package com.irvinsegura.routeplanner.sales.domain.model;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A run of the territory optimizer and, once solved, the rep and days it proposes for each store. Nothing changes
 * until a planner applies it.
 *
 * @param hardScore broken rules (a rep on a day off, an overloaded day); 0 when the territory is feasible
 * @param softScore how good it is, in meters of spread plus the weighted cost of uneven days and changes; null until
 *        solved
 */
public record TerritoryPlan(UUID id, Status status, int maxVisitsPerDay, int timeLimitSeconds, Long hardScore,
        Long softScore, String error, UUID createdBy, Instant createdAt, Instant solvedAt, Instant appliedAt) {

    public static final int MIN_SECONDS = 5;
    public static final int MAX_SECONDS = 600;
    public static final int MAX_VISITS_PER_DAY = 200;

    public enum Status {
        SOLVING, SOLVED, APPLIED, FAILED
    }

    /** One store's rep and days in the plan. */
    public record Assignment(UUID locationId, UUID repId, List<Slot> slots) {

        public Assignment {
            slots = List.copyOf(slots);
        }
    }
}
