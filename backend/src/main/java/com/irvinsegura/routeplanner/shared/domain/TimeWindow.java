package com.irvinsegura.routeplanner.shared.domain;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Local hours within one day, such as when a store receives deliveries. Windows never cross midnight.
 */
public record TimeWindow(LocalTime opens, LocalTime closes) {

    private static final String FORMAT_HINT = "Write windows as HH:MM-HH:MM, e.g. 08:00-11:00";

    public TimeWindow {
        if (opens == null || closes == null || !opens.isBefore(closes)) {
            throw new InvalidTimeWindowException("A window must open before it closes, e.g. 08:00-11:00");
        }
    }

    /**
     * Parses {@code 08:00-11:00}; {@code 8:00-11:00} works too.
     */
    public static TimeWindow parse(String text) {
        String[] parts = text.strip().split("\\s*-\\s*");
        if (parts.length != 2) {
            throw new InvalidTimeWindowException(FORMAT_HINT);
        }
        try {
            return new TimeWindow(LocalTime.parse(pad(parts[0])), LocalTime.parse(pad(parts[1])));
        } catch (DateTimeParseException e) {
            throw new InvalidTimeWindowException(FORMAT_HINT);
        }
    }

    /**
     * Parses several windows separated by spaces, commas or semicolons, such as {@code 08:00-11:00 16:00-18:00}.
     * Blank text means none.
     */
    public static List<TimeWindow> parseList(String text) {
        List<TimeWindow> windows = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return windows;
        }
        for (String part : text.strip().split("[\\s,;]+")) {
            if (!part.isBlank()) {
                windows.add(parse(part));
            }
        }
        return sortedWithoutOverlaps(windows);
    }

    /**
     * The windows of one day sorted by opening time.
     *
     * @throws InvalidTimeWindowException if two of them overlap
     */
    public static List<TimeWindow> sortedWithoutOverlaps(List<TimeWindow> windows) {
        List<TimeWindow> sorted = windows.stream().sorted(Comparator.comparing(TimeWindow::opens)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).opens().isBefore(sorted.get(i - 1).closes())) {
                throw new InvalidTimeWindowException("Windows of the same day must not overlap");
            }
        }
        return sorted;
    }

    @Override
    public String toString() {
        return opens + "-" + closes;
    }

    private static String pad(String time) {
        String trimmed = time.strip();
        return trimmed.length() == 4 ? "0" + trimmed : trimmed;
    }
}
