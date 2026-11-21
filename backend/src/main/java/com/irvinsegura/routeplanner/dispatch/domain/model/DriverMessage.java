package com.irvinsegura.routeplanner.dispatch.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One message in the general conversation of a driver's day with the office.
 *
 * @param id given by whoever writes it, so a message sent again is stored once
 * @param authorId the operator's user id, or the driver's id
 */
public record DriverMessage(UUID id, UUID driverId, LocalDate serviceDate, MessageAuthor author, UUID authorId,
        String body, Instant createdAt) {

    public static final int MAX_BODY = IncidentMessage.MAX_BODY;

    public DriverMessage {
        body = body == null ? "" : body.strip();
        if (body.isEmpty()) {
            throw new InvalidDispatchException("Write the message");
        }
        if (body.length() > MAX_BODY) {
            throw new InvalidDispatchException("The message is too long (at most %d characters)"
                    .formatted(MAX_BODY));
        }
    }
}
