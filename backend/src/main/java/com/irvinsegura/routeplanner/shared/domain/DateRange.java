package com.irvinsegura.routeplanner.shared.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Days from {@code from} to {@code to}, both included, for listings that must stay short.
 */
public record DateRange(LocalDate from, LocalDate to) {

    public DateRange {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (to.isBefore(from)) {
            throw new InvalidDateRangeException("The range ends before it starts");
        }
    }

    /**
     * @param maxDays how many days the range may cover at most
     */
    public static DateRange of(LocalDate from, LocalDate to, int maxDays) {
        DateRange range = new DateRange(from, to);
        if (range.days() > maxDays) {
            throw new InvalidDateRangeException("Choose at most %d days".formatted(maxDays));
        }
        return range;
    }

    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    public static class InvalidDateRangeException extends DomainException {

        public InvalidDateRangeException(String message) {
            super("INVALID_DATE_RANGE", message);
        }
    }
}
