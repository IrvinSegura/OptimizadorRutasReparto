package com.irvinsegura.routeplanner.fleet.domain.model;

import java.time.LocalTime;

/**
 * One weekly shift: a driver works at most one per day.
 */
public record Shift(LocalTime starts, LocalTime ends) {

    public Shift {
        if (starts == null || ends == null || !starts.isBefore(ends)) {
            throw new InvalidFleetException("A shift must start before it ends");
        }
    }
}
