package com.irvinsegura.routeplanner.sales.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * A sales rep's day: the stores due that day, in the order to visit them.
 *
 * @param leavesAt null when no visit fits the rep's day
 */
public record SalesRoute(UUID id, LocalDate visitDate, UUID repId, LocalTime leavesAt, LocalTime returnsAt,
        long distanceMeters, Instant builtAt, List<SalesVisit> visits) {

    public SalesRoute {
        visits = List.copyOf(visits);
    }

    public enum VisitStatus {
        PENDING, ORDERED, NO_ORDER
    }

    /**
     * @param sequence 1 for the first store; null for one that did not fit the day, which the rep may still visit
     * @param orderId the order taken, if any
     * @param orderRef its reference in the orders module
     * @param deliveryDate when that order is delivered
     */
    public record SalesVisit(UUID id, UUID routeId, UUID locationId, UUID customerId, Integer sequence,
            LocalTime arrivesAt, LocalTime departsAt, VisitStatus status, String noOrderReason, UUID orderId,
            String orderRef, LocalDate deliveryDate, Instant recordedAt) {

        public boolean recorded() {
            return status != VisitStatus.PENDING;
        }
    }
}
