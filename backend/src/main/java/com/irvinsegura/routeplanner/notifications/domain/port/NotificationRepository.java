package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Notices of the bound organization.
 */
public interface NotificationRepository {

    /**
     * @return false when the stop already has a notice of that kind on that channel, which is then left as it was
     */
    default boolean queueIfAbsent(Notice notice) {
        return queueIfAbsent(notice, NO_REFERENCE);
    }

    /** What notices sent once per stop, kind and channel are told apart by. */
    UUID NO_REFERENCE = new UUID(0, 0);

    /**
     * @param referenceId what this notice is about when a stop may get several of its kind (the answered request)
     * @return false when the stop already has that notice on that channel
     */
    boolean queueIfAbsent(Notice notice, UUID referenceId);

    /**
     * Takes up to {@code limit} queued notices that are due, and pushes their next attempt to {@code leaseUntil}, so
     * another instance running the job at the same time skips them, and a crash halfway leaves them to be tried
     * again once the lease runs out.
     */
    List<Notice> claimDue(Instant now, Instant leaseUntil, int limit);

    void markSent(UUID id, int attempts, String providerMessageId, Instant now);

    void markRetry(UUID id, int attempts, Instant nextAttemptAt, String error, Instant now);

    void markFailed(UUID id, int attempts, String error, Instant now);

    /** Drops a queued notice that no longer makes sense, saying why. */
    void markSkipped(UUID id, String reason, Instant now);

    /**
     * What WhatsApp reported about a message it accepted. Statuses only move forward, and a failure report counts
     * only before the message was delivered.
     */
    void reportStatus(String providerMessageId, NoticeStatus status, String error, Instant now);

    List<Notice> ofStop(UUID stopId);

    List<Notice> onDay(LocalDate date);
}
