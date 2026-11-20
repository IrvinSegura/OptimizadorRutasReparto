package com.irvinsegura.routeplanner.analytics.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Where deliveries really happen at each place, learned from where the phone was when the driver recorded the proof.
 * When the last proofs agree on a spot noticeably away from the place's point (the back door, the loading dock, a pin
 * dropped on the wrong block) that spot is suggested; nothing moves until a person applies it.
 */
public final class LearnedLocations {

    /** The proofs a place is learned from: the most recent ones. */
    public static final int RECENT_PROOFS = 8;
    /** Fewer proofs than this say too little. */
    public static final int MIN_PROOFS = 4;
    /** Closer than this to the current point, the driver is just parked across the street. */
    public static final double NOTICEABLE_METERS = 80;
    /** The proofs agree when this share of them fall within {@link #AGREEMENT_METERS} of their median. */
    public static final double AGREEMENT_SHARE = 0.75;
    public static final double AGREEMENT_METERS = 60;
    // A dismissed suggestion stays hidden while the learned spot moves less than this
    private static final double SAME_SPOT_METERS = 40;

    private LearnedLocations() {
    }

    /**
     * The recent proof points at a place, most recent first.
     */
    public record Proofs(UUID locationId, List<GeoPoint> points, LocalDate lastVisit) {

        public Proofs {
            points = List.copyOf(points);
        }
    }

    /**
     * @param agreeing the proofs within {@link #AGREEMENT_METERS} of the suggested point
     * @param distanceMeters from the current point to the suggested one
     */
    public record Suggestion(Proofs proofs, GeoPoint current, GeoPoint suggested, int agreeing,
            double distanceMeters) {
    }

    /**
     * The point to deliver at instead of the current one, when the proofs agree on a spot noticeably away from it.
     */
    public static Optional<Suggestion> suggest(Proofs proofs, GeoPoint current) {
        List<GeoPoint> points = proofs.points();
        if (points.size() < MIN_PROOFS || current == null) {
            return Optional.empty();
        }
        // The median of each coordinate: one proof recorded down the road does not drag it
        GeoPoint median = new GeoPoint(median(points.stream().mapToDouble(GeoPoint::latitude).toArray()),
                median(points.stream().mapToDouble(GeoPoint::longitude).toArray()));
        int agreeing = (int) points.stream().filter(point -> point.distanceMetersTo(median) <= AGREEMENT_METERS)
                .count();
        if (agreeing < Math.ceil(points.size() * AGREEMENT_SHARE)) {
            return Optional.empty();
        }
        double distance = current.distanceMetersTo(median);
        if (distance < NOTICEABLE_METERS) {
            return Optional.empty();
        }
        GeoPoint rounded = new GeoPoint(round(median.latitude()), round(median.longitude()));
        return Optional.of(new Suggestion(proofs, current, rounded, agreeing, distance));
    }

    /**
     * Whether a suggestion someone dismissed still stands: it stays hidden while the learned spot barely moves.
     */
    public static boolean dismissed(Suggestion suggestion, GeoPoint dismissedPoint) {
        return dismissedPoint != null && suggestion.suggested().distanceMetersTo(dismissedPoint) < SAME_SPOT_METERS;
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    // Six decimals is about 10 cm: plenty for a door
    private static double round(double degrees) {
        return Math.round(degrees * 1_000_000) / 1_000_000.0;
    }
}
