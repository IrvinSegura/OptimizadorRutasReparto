package com.irvinsegura.routeplanner.dispatch.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * One message in an incident's thread between the office and the driver.
 *
 * @param id given by whoever writes it, so a message sent again is stored once
 * @param authorId the operator's user id, or the driver's id
 */
public record IncidentMessage(UUID id, UUID incidentId, MessageAuthor author, UUID authorId, String body,
        Instant createdAt) {

    public static final int MAX_BODY = 1000;

    public IncidentMessage {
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
