package com.irvinsegura.routeplanner.sales.domain.model;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * How often a sales rep visits a store's location to take its order, and, once a territory plan is applied, who
 * visits it and on which days.
 *
 * @param visitsPerWeek for weekly visits, 1 to 6; 1 otherwise
 * @param allowedDays the weekdays the store may be visited on
 * @param visitMinutes how long a visit takes, order included
 * @param repId the sales rep who visits it; null until a territory plan places it
 * @param slots the days of the cycle it is visited on, one per visit; empty until a plan places it
 */
public record VisitPlan(UUID locationId, UUID customerId, VisitFrequency frequency, int visitsPerWeek,
        Set<DayOfWeek> allowedDays, int visitMinutes, UUID repId, List<Slot> slots) {

    public static final int MAX_VISITS_PER_WEEK = 6;
    public static final int DEFAULT_VISIT_MINUTES = 10;

    public VisitPlan {
        if (locationId == null || customerId == null || frequency == null) {
            throw new InvalidVisitPlanException("A visit plan needs the place and how often it is visited");
        }
        visitsPerWeek = frequency == VisitFrequency.WEEKLY ? visitsPerWeek : 1;
        if (visitsPerWeek < 1 || visitsPerWeek > MAX_VISITS_PER_WEEK) {
            throw new InvalidVisitPlanException("A store is visited 1 to 6 times a week");
        }
        allowedDays = allowedDays == null || allowedDays.isEmpty() ? EnumSet.range(DayOfWeek.MONDAY,
                DayOfWeek.SATURDAY) : EnumSet.copyOf(allowedDays);
        allowedDays = Set.copyOf(allowedDays);
        if (allowedDays.size() < visitsPerWeek) {
            throw new InvalidVisitPlanException("%d visits a week need at least %d days to choose from"
                    .formatted(visitsPerWeek, visitsPerWeek));
        }
        if (visitMinutes < 1 || visitMinutes > 120) {
            throw new InvalidVisitPlanException("A visit takes 1 to 120 minutes");
        }
        slots = slots == null ? List.of() : List.copyOf(slots);
        if (repId == null && !slots.isEmpty()) {
            throw new InvalidVisitPlanException("A store placed on days needs its sales rep");
        }
    }

    /** Whether the rep visits it on the date. */
    public boolean dueOn(LocalDate date) {
        return repId != null && slots.stream().anyMatch(slot -> frequency.happensOn(slot, date));
    }

    /** The same settings without who visits it and when: they no longer fit. */
    public VisitPlan unplaced() {
        return new VisitPlan(locationId, customerId, frequency, visitsPerWeek, allowedDays, visitMinutes, null,
                List.of());
    }

    /** Placed by a territory plan. */
    public VisitPlan placed(UUID rep, List<Slot> placedSlots) {
        return new VisitPlan(locationId, customerId, frequency, visitsPerWeek, allowedDays, visitMinutes, rep,
                placedSlots);
    }

    /** Whether the slots still fit how often and on which days it is visited. */
    public boolean fits(List<Slot> candidate) {
        return candidate.size() == visitsPerWeek && candidate.stream()
                .allMatch(slot -> allowedDays.contains(slot.day()) && slot.week() < frequency.everyWeeks());
    }

    public static class InvalidVisitPlanException extends DomainException {

        public InvalidVisitPlanException(String message) {
            super("INVALID_VISIT_PLAN", message);
        }
    }
}
