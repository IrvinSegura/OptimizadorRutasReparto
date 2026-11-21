package com.irvinsegura.routeplanner.dispatch;

import java.util.UUID;

/**
 * What a customer tells the driver from their tracking page reaches the stop as a note. The organization must be
 * bound.
 */
public interface CustomerNotes {

    /**
     * Adds the note to the stop the driver downloads, while the stop is still to be visited.
     *
     * @return false when the stop is gone or already closed
     */
    boolean addCustomerNote(UUID stopId, String note);
}
