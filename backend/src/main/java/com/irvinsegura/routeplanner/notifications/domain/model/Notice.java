package com.irvinsegura.routeplanner.notifications.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One message to one customer: a kind of notice of a stop, on one channel. The body is kept as the customer read it
 * (for WhatsApp, the template's variables), so the panel shows what was said.
 *
 * @param subject email only
 * @param templateName WhatsApp only
 * @param templateParameters WhatsApp only: the body variables in order
 * @param nextAttemptAt when the delivery job may try it, while queued
 * @param providerMessageId the id WhatsApp gave the message, which its status reports refer to
 */
public record Notice(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, NoticeKind kind,
        NoticeChannel channel, String recipient, String subject, String body, String templateName,
        String templateLanguage, List<String> templateParameters, NoticeStatus status, int attempts,
        Instant nextAttemptAt, String lastError, String providerMessageId, Instant createdAt, Instant sentAt) {

    public static final int MAX_ERROR = 500;

    /** Waits before each new attempt after a failure that may pass: about an hour and a half in all. */
    public static final List<Duration> RETRY_DELAYS = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(8), Duration.ofMinutes(32), Duration.ofHours(1));

    public Notice {
        templateParameters = templateParameters == null ? List.of() : List.copyOf(templateParameters);
    }

    public static Notice queue(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, NoticeKind kind,
            NoticeChannel channel, String recipient, String subject, String body, String templateName,
            String templateLanguage, List<String> templateParameters, Instant now) {
        return new Notice(id, stopId, routeId, serviceDate, kind, channel, recipient, subject, body, templateName,
                templateLanguage, templateParameters, NoticeStatus.QUEUED, 0, now, null, null, now, null);
    }

    /**
     * When to try again after the given number of failed attempts; empty once the retries are used up.
     */
    public static Optional<Instant> retryAfter(int failedAttempts, Instant now) {
        if (failedAttempts < 1 || failedAttempts > RETRY_DELAYS.size()) {
            return Optional.empty();
        }
        return Optional.of(now.plus(RETRY_DELAYS.get(failedAttempts - 1)));
    }

    public static String shortError(String error) {
        if (error == null || error.isBlank()) {
            return "Unknown error";
        }
        String flat = error.replaceAll("\\s+", " ").strip();
        return flat.length() <= MAX_ERROR ? flat : flat.substring(0, MAX_ERROR - 1) + "…";
    }
}
