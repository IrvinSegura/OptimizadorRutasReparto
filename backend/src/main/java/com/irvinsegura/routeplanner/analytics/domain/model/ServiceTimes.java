package com.irvinsegura.routeplanner.analytics.domain.model;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * How long visits really take at each place, learned from the last deliveries there: arrival to proof, the median so
 * one forgotten tap does not move it. A place with too few visits, or whose time already matches, suggests nothing;
 * nothing changes until a person applies the suggestion.
 */
public final class ServiceTimes {

    /** The visits a place's time is learned from: the most recent ones. */
    public static final int RECENT_VISITS = 20;
    /** Fewer visits than this say too little. */
    public static final int MIN_VISITS = 5;
    /** Shorter visits are taps in a row, longer ones a proof sent at the end of the day: neither is a visit. */
    public static final int SHORTEST_SECONDS = 30;
    public static final int LONGEST_SECONDS = 4 * 3600;

    // A difference smaller than both of these is not worth a new plan
    private static final long NOTICEABLE_SECONDS = 120;
    private static final double NOTICEABLE_SHARE = 0.2;

    private ServiceTimes() {
    }

    /**
     * What the recent deliveries at a place show.
     *
     * @param lowSeconds the first quartile, {@code highSeconds} the third: how much visits vary
     */
    public record Learned(UUID locationId, String customerCode, String customerName, int visits, double medianSeconds,
            double lowSeconds, double highSeconds, LocalDate lastVisit) {
    }

    /**
     * @param suggestedSeconds whole minutes, between 1 and 240
     */
    public record Suggestion(Learned learned, int currentSeconds, int suggestedSeconds) {

        public int differenceSeconds() {
            return suggestedSeconds - currentSeconds;
        }
    }

    /**
     * The time to plan with instead of the current one, when the visits show a noticeable difference.
     */
    public static Optional<Suggestion> suggest(Learned learned, int currentSeconds) {
        if (learned.visits() < MIN_VISITS) {
            return Optional.empty();
        }
        long minutes = Math.clamp(Math.round(learned.medianSeconds() / 60.0), 1, LONGEST_SECONDS / 60);
        int suggested = Math.toIntExact(minutes * 60);
        long difference = Math.abs(suggested - currentSeconds);
        if (difference < NOTICEABLE_SECONDS || difference < currentSeconds * NOTICEABLE_SHARE) {
            return Optional.empty();
        }
        return Optional.of(new Suggestion(learned, currentSeconds, suggested));
    }

    /**
     * Whether a suggestion someone dismissed still stands: it is hidden until the visits point somewhere noticeably
     * different.
     */
    public static boolean dismissed(Suggestion suggestion, Integer dismissedSeconds) {
        return dismissedSeconds != null
                && Math.abs(suggestion.suggestedSeconds() - dismissedSeconds) < NOTICEABLE_SECONDS;
    }
}
