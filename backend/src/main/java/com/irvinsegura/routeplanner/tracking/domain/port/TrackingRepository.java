package com.irvinsegura.routeplanner.tracking.domain.port;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.Ping;
import com.irvinsegura.routeplanner.tracking.domain.model.TrackingModel.StopEta;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's GPS points, last positions and arrival estimates.
 */
public interface TrackingRepository {

    record LastPosition(UUID routeId, LocalDate serviceDate, Ping ping) {
    }

    /**
     * @param source PLAN before the vehicle sent a position, GPS after
     */
    record StoredEta(UUID stopId, Instant eta, Instant computedAt, String source) {
    }

    /**
     * Stores the points in one statement and moves the last position forward to the newest one.
     */
    void record(UUID routeId, LocalDate serviceDate, List<Ping> pings, Instant receivedAt);

    Optional<LastPosition> lastPosition(UUID routeId);

    List<LastPosition> lastPositionsOn(LocalDate date);

    /**
     * The route's points recorded after the instant, oldest first.
     */
    List<Ping> pingsSince(UUID routeId, Instant after);

    /**
     * The route's path, simplified to a few meters, oldest first.
     */
    List<GeoPoint> trace(UUID routeId);

    /** The length of the route's GPS path smoothed like {@link #trace}; null with fewer than two points. */
    Long drivenMeters(UUID routeId);

    void replaceEtas(UUID routeId, List<StopEta> etas, Instant computedAt, String source);

    List<StoredEta> etas(UUID routeId);

    /**
     * Keeps these estimates as the first ones of their stops; a stop that already has one keeps it.
     */
    void recordFirstEtas(UUID routeId, List<StopEta> etas, Instant computedAt, String source);

    /** The first estimate of each of these stops that has one, whatever route it is on now. */
    List<StoredEta> firstEtas(Collection<UUID> stopIds);

    /**
     * Makes sure the month of the day has its partition for GPS points.
     */
    void ensurePartition(LocalDate month);

    /**
     * Drops the months that ended before the day.
     *
     * @return how many months were dropped
     */
    int dropPartitionsBefore(LocalDate day);

    /**
     * Deletes the bound organization's points, last positions and estimates from before the instant.
     *
     * @return how many points were deleted
     */
    int deleteBefore(Instant cutoff);
}
