package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.text.Normalizer;
import java.time.DayOfWeek;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The hours a place receives deliveries on each day of the week; there may be several windows a day (8–11 and 16–18).
 * A day without windows receives at any time.
 */
public record WeeklyWindows(Map<DayOfWeek, List<TimeWindow>> days) {

    // Monday to Saturday: most stores receive suppliers six days a week
    public static final Set<DayOfWeek> WORKING_DAYS = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);

    private static final String DAY_LETTERS = "LMXJVSD";

    public WeeklyWindows {
        Map<DayOfWeek, List<TimeWindow>> copy = new EnumMap<>(DayOfWeek.class);
        days.forEach((day, windows) -> {
            if (!windows.isEmpty()) {
                copy.put(day, TimeWindow.sortedWithoutOverlaps(windows));
            }
        });
        days = Map.copyOf(copy);
    }

    public static WeeklyWindows none() {
        return new WeeklyWindows(Map.of());
    }

    public static WeeklyWindows sameOn(Set<DayOfWeek> days, List<TimeWindow> windows) {
        Map<DayOfWeek, List<TimeWindow>> map = new EnumMap<>(DayOfWeek.class);
        days.forEach(day -> map.put(day, windows));
        return new WeeklyWindows(map);
    }

    public List<TimeWindow> on(DayOfWeek day) {
        return days.getOrDefault(day, List.of());
    }

    /**
     * Parses days as people write them: {@code L-S} (Monday to Saturday), {@code L,M,X,J,V}, {@code 1-5} (ISO numbers,
     * 1 is Monday) or {@code todos}. Blank means Monday to Saturday.
     */
    public static Set<DayOfWeek> parseDays(String text) {
        if (text == null || text.isBlank()) {
            return WORKING_DAYS;
        }
        String normalized = Normalizer.normalize(text.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT);
        if (normalized.equals("TODOS") || normalized.equals("ALL")) {
            return EnumSet.allOf(DayOfWeek.class);
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String part : normalized.split("[\\s,;]+")) {
            String[] range = part.split("-");
            if (range.length == 1) {
                days.add(day(range[0]));
            } else if (range.length == 2) {
                int from = day(range[0]).getValue();
                int to = day(range[1]).getValue();
                for (int value = from; ; value = value % 7 + 1) {
                    days.add(DayOfWeek.of(value));
                    if (value == to) {
                        break;
                    }
                }
            } else {
                throw invalidDays(text);
            }
        }
        return days;
    }

    private static DayOfWeek day(String token) {
        if (token.length() == 1 && Character.isDigit(token.charAt(0))) {
            int value = token.charAt(0) - '0';
            if (value >= 1 && value <= 7) {
                return DayOfWeek.of(value);
            }
        }
        int letter = token.length() == 1 ? DAY_LETTERS.indexOf(token.charAt(0)) : -1;
        if (letter < 0) {
            throw invalidDays(token);
        }
        return DayOfWeek.of(letter + 1);
    }

    private static InvalidCustomerException invalidDays(String text) {
        return new InvalidCustomerException(
                "Unknown days '%s': use letters L M X J V S D, numbers 1-7 or ranges such as L-S".formatted(text));
    }
}
