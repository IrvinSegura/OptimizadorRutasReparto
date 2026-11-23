package com.irvinsegura.routeplanner.notifications.domain.model;

/**
 * Where a notice is. WhatsApp reports delivered and read later through its webhook; email stops at sent.
 */
public enum NoticeStatus {
    QUEUED,
    SENT,
    DELIVERED,
    READ,
    FAILED,
    /** Never sent: its stop closed while it waited in the queue, so it would only have confused the customer. */
    SKIPPED;

    /**
     * Statuses only move forward: a late "delivered" report never undoes "read".
     */
    public boolean isBefore(NoticeStatus other) {
        return other != FAILED && other != SKIPPED && ordinal() < other.ordinal();
    }
}
