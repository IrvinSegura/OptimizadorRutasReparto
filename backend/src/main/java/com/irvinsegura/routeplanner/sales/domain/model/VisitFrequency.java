package com.irvinsegura.routeplanner.sales.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * How often a sales rep visits a store. Visits repeat over a cycle of four weeks, numbered 0 to 3 from a fixed Monday,
 * so every week of the year has the same number in every organization and a fortnightly store keeps its week.
 */
public enum VisitFrequency {

    /** One or more times every week, on the same weekdays. */
    WEEKLY(1),
    /** Once every two weeks: weeks 0 and 2, or 1 and 3. */
    FORTNIGHTLY(2),
    /** Once every four weeks. */
    FOUR_WEEKLY(4);

    /** The weeks of the cycle. */
    public static final int CYCLE_WEEKS = 4;
    // A Monday: week 0 of a cycle. Any Monday works; changing it would move every fortnightly store to the other week
    private static final LocalDate CYCLE_START = LocalDate.of(2024, 1, 1);

    private final int everyWeeks;

    VisitFrequency(int everyWeeks) {
        this.everyWeeks = everyWeeks;
    }

    /** 1, 2 or 4. */
    public int everyWeeks() {
        return everyWeeks;
    }

    /** The week of the cycle a date falls in, 0 to 3. */
    public static int cycleWeek(LocalDate date) {
        LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return (int) Math.floorMod(ChronoUnit.WEEKS.between(CYCLE_START, monday), CYCLE_WEEKS);
    }

    /**
     * Whether a visit placed on {@code slot} happens on the date. For a weekly visit only the weekday counts; a
     * fortnightly one on week 1 also happens on week 3.
     */
    public boolean happensOn(Slot slot, LocalDate date) {
        return slot.day() == date.getDayOfWeek() && slot.week() == cycleWeek(date) % everyWeeks;
    }

    /**
     * The days of the cycle, 0 to 27, a visit on the slot takes place on.
     */
    public List<Integer> cycleDays(Slot slot) {
        List<Integer> days = new ArrayList<>();
        for (int week = slot.week(); week < CYCLE_WEEKS; week += everyWeeks) {
            days.add(week * 7 + slot.day().getValue() - 1);
        }
        return days;
    }

    /**
     * The slots a visit of this frequency may take on those weekdays: weekly ones only use week 0, since they repeat
     * every week.
     */
    public List<Slot> slots(Iterable<DayOfWeek> days) {
        List<Slot> slots = new ArrayList<>();
        for (int week = 0; week < everyWeeks; week++) {
            for (DayOfWeek day : days) {
                slots.add(new Slot(week, day));
            }
        }
        return slots;
    }

    /**
     * A day of the cycle a visit takes place on.
     *
     * @param week 0 for weekly visits; 0 or 1 for fortnightly ones; 0 to 3 for those every four weeks
     */
    public record Slot(int week, DayOfWeek day) {

        public Slot {
            if (week < 0 || week >= CYCLE_WEEKS || day == null) {
                throw new IllegalArgumentException("A slot is a week from 0 to 3 and a weekday");
            }
        }

        /** The slot as stored: the day of the cycle, 0 to 27. */
        public int index() {
            return week * 7 + day.getValue() - 1;
        }

        public static Slot ofIndex(int index) {
            return new Slot(index / 7, DayOfWeek.of(index % 7 + 1));
        }
    }
}
