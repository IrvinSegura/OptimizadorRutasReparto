package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.util.List;

/**
 * What the plan said about the place, copied when the route was created.
 */
public record StopSnapshot(String customerCode, String address, String phone, String accessNotes,
        List<TimeWindow> windows, List<Long> delivery, List<Long> pickup, List<String> notes) {

    public StopSnapshot {
        windows = windows == null ? List.of() : List.copyOf(windows);
        delivery = delivery == null ? List.of() : List.copyOf(delivery);
        pickup = pickup == null ? List.of() : List.copyOf(pickup);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }
}
