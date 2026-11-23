package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.AlreadyRepliedException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidCustomerRequestException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Something a customer asks from their tracking page. The dispatchers see it as an alert; how to deliver also reaches
 * the driver as a note on the stop.
 *
 * @param message what the customer wrote; required to give instructions or report a problem
 * @param preferredDate RESCHEDULE only: the day they would rather receive, after the planned one
 * @param reply the office's answer, sent to the customer and shown on their page; null until it answers
 * @param repliedBy the operator who answered
 */
public record CustomerRequest(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, String customerName,
        Kind kind, String message, LocalDate preferredDate, Instant createdAt, String reply, Instant repliedAt,
        UUID repliedBy) {

    public static final int MAX_MESSAGE = 500;
    public static final int MAX_REPLY = 500;
    /** More than this on one delivery is a conversation: the page offers the phone instead. */
    public static final int MAX_PER_STOP = 5;
    /** How far ahead a customer may move the delivery. */
    public static final int MAX_DAYS_AHEAD = 30;

    public enum Kind {
        /** Nobody will be there to receive. */
        NOT_AVAILABLE,
        /** Another day, please. */
        RESCHEDULE,
        /** How to deliver: where to park, who to ask for, a gate code. */
        INSTRUCTIONS,
        /** Something is wrong with what was delivered. */
        PROBLEM;

        /** A problem is reported after the delivery; the rest only make sense before it. */
        public boolean afterDelivery() {
            return this == PROBLEM;
        }
    }

    public CustomerRequest {
        Objects.requireNonNull(id);
        Objects.requireNonNull(stopId);
        Objects.requireNonNull(routeId);
        Objects.requireNonNull(serviceDate);
        Objects.requireNonNull(createdAt);
        if (kind == null) {
            throw new InvalidCustomerRequestException("Say what you need");
        }
        message = message == null || message.isBlank() ? null : message.strip();
        if (message != null && message.length() > MAX_MESSAGE) {
            throw new InvalidCustomerRequestException("Write at most %d characters".formatted(MAX_MESSAGE));
        }
        if ((kind == Kind.INSTRUCTIONS || kind == Kind.PROBLEM) && message == null) {
            throw new InvalidCustomerRequestException("Write what the driver or the office should know");
        }
        if (kind == Kind.RESCHEDULE) {
            if (preferredDate == null || !preferredDate.isAfter(serviceDate)
                    || preferredDate.isAfter(serviceDate.plusDays(MAX_DAYS_AHEAD))) {
                throw new InvalidCustomerRequestException(
                        "Choose a day after the delivery and within %d days".formatted(MAX_DAYS_AHEAD));
            }
        } else {
            preferredDate = null;
        }
        reply = reply == null || reply.isBlank() ? null : reply.strip();
        if (reply != null && (reply.length() > MAX_REPLY || repliedAt == null)) {
            throw new InvalidCustomerRequestException("Write at most %d characters".formatted(MAX_REPLY));
        }
    }

    /** A request just made, with no answer yet. */
    public CustomerRequest(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, String customerName, Kind kind,
            String message, LocalDate preferredDate, Instant createdAt) {
        this(id, stopId, routeId, serviceDate, customerName, kind, message, preferredDate, createdAt, null, null, null);
    }

    public boolean replied() {
        return reply != null;
    }

    /**
     * The office answers once; what it says goes to the customer as it is.
     */
    public CustomerRequest repliedWith(String text, UUID by, Instant at) {
        if (replied()) {
            throw new AlreadyRepliedException();
        }
        if (text == null || text.isBlank()) {
            throw new InvalidCustomerRequestException("Write the answer");
        }
        return new CustomerRequest(id, stopId, routeId, serviceDate, customerName, kind, message, preferredDate,
                createdAt, text, at, by);
    }
}
