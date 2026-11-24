package com.irvinsegura.routeplanner.orders.domain.model;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Something to deliver to, or pick up from, a customer location on a service date.
 *
 * @param externalRef the order's id in the distributor's ERP; unique within the organization, it makes imports and
 *        integrations idempotent. Null for orders captured by hand
 * @param demand what is delivered, per capacity dimension of the organization in base units (g, cm3, pieces)
 * @param pickup what is collected (returnable crates, returns), aligned like {@code demand}
 * @param window hours specific to this order; null uses the location's windows for the day
 * @param amountDueCents what the driver collects on delivery, in cents of {@code currency}; null for nothing
 * @param version increases with every change, so two people editing the same order do not overwrite each other
 */
public record Order(
        UUID id,
        String externalRef,
        UUID customerId,
        UUID locationId,
        LocalDate serviceDate,
        OrderKind kind,
        OrderPriority priority,
        List<Long> demand,
        List<Long> pickup,
        TimeWindow window,
        Set<VehicleSkill> requiredSkills,
        Long amountDueCents,
        String currency,
        String notes,
        OrderStatus status,
        int version,
        Instant createdAt) {

    private static final Pattern REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/#-]{0,59}");
    private static final long MAX_AMOUNT_CENTS = 100_000_000_00L;

    public Order {
        externalRef = externalRef == null || externalRef.isBlank() ? null : externalRef.strip();
        notes = notes == null || notes.isBlank() ? null : notes.strip();
        demand = List.copyOf(demand);
        pickup = List.copyOf(pickup);
        requiredSkills = Set.copyOf(requiredSkills);
        if (customerId == null || locationId == null || serviceDate == null || kind == null || priority == null
                || status == null || createdAt == null) {
            throw new InvalidOrderException("An order needs a customer location, a date, a kind and a priority");
        }
        if (externalRef != null && !REF.matcher(externalRef).matches()) {
            throw new InvalidOrderException(
                    "The reference must be 1 to 60 letters, digits or . _ / # - and start with a letter or digit");
        }
        if (notes != null && notes.length() > 500) {
            throw new InvalidOrderException("Notes are too long (at most 500 characters)");
        }
        if (demand.isEmpty() || demand.size() != pickup.size()) {
            throw new InvalidOrderException("Demand and pickup need one value per capacity dimension");
        }
        if (demand.stream().anyMatch(value -> value == null || value < 0)
                || pickup.stream().anyMatch(value -> value == null || value < 0)) {
            throw new InvalidOrderException("Quantities cannot be negative");
        }
        boolean delivers = demand.stream().anyMatch(value -> value > 0);
        boolean collects = pickup.stream().anyMatch(value -> value > 0);
        switch (kind) {
            case DELIVERY -> {
                if (collects) {
                    throw new InvalidOrderException("A delivery collects nothing; use DELIVERY_AND_RETURN");
                }
            }
            case PICKUP -> {
                if (delivers) {
                    throw new InvalidOrderException("A pickup delivers nothing; use DELIVERY_AND_RETURN");
                }
                if (!collects) {
                    throw new InvalidOrderException("A pickup needs something to collect");
                }
            }
            case DELIVERY_AND_RETURN -> {
                if (!collects) {
                    throw new InvalidOrderException("Say what is returned, or make it a DELIVERY");
                }
            }
        }
        if (amountDueCents != null && (amountDueCents < 0 || amountDueCents > MAX_AMOUNT_CENTS)) {
            throw new InvalidOrderException("The amount to collect must be between 0 and 100,000,000.00");
        }
        if (amountDueCents != null && (currency == null || !currency.matches("[A-Z]{3}"))) {
            throw new IllegalArgumentException("An amount needs its currency");
        }
    }

    /**
     * Quantities aligned with {@code dimensions} capacity dimensions; null or empty means none.
     */
    public static List<Long> quantities(List<Long> values, int dimensions) {
        if (values == null || values.isEmpty()) {
            return Collections.nCopies(dimensions, 0L);
        }
        if (values.size() != dimensions) {
            throw new InvalidOrderException("Give one quantity per capacity dimension of the organization (%d)"
                    .formatted(dimensions));
        }
        return values;
    }

    /**
     * New details; only a pending order changes, since a planned one is already on a truck's route.
     */
    public Order edited(UUID customerId, UUID locationId, LocalDate serviceDate, OrderKind kind,
            OrderPriority priority, List<Long> demand, List<Long> pickup, TimeWindow window,
            Set<VehicleSkill> requiredSkills, Long amountDueCents, String notes) {
        if (status != OrderStatus.PENDING) {
            throw new OrderStateException("Only pending orders change; this one is " + status);
        }
        return new Order(id, externalRef, customerId, locationId, serviceDate, kind, priority, demand, pickup, window,
                requiredSkills, amountDueCents, currency, notes, status, version, createdAt);
    }

    public Order movedTo(OrderStatus target) {
        if (!status.canMoveTo(target)) {
            throw new OrderStateException("An order %s cannot become %s".formatted(status, target));
        }
        return withStatus(target, serviceDate);
    }

    /**
     * Back to pending on another day; a failed order keeps its history.
     */
    public Order rescheduledTo(LocalDate date) {
        if (status != OrderStatus.PENDING && status != OrderStatus.FAILED) {
            throw new OrderStateException("Only pending or failed orders are rescheduled; this one is " + status);
        }
        return withStatus(OrderStatus.PENDING, date);
    }

    private Order withStatus(OrderStatus target, LocalDate date) {
        return new Order(id, externalRef, customerId, locationId, date, kind, priority, demand, pickup, window,
                requiredSkills, amountDueCents, currency, notes, target, version, createdAt);
    }
}
