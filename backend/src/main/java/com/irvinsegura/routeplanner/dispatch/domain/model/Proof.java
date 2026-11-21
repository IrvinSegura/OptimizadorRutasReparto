package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the driver recorded when finishing a stop.
 *
 * @param distanceToCustomerMeters from where the phone was to the customer's point; null without a position
 * @param outsideGeofence farther than the organization's geofence radius
 */
public record Proof(
        UUID stopId,
        String receivedBy,
        UUID signatureFileId,
        List<UUID> photoFileIds,
        int returnedContainers,
        long amountCollectedCents,
        PaymentMethod paymentMethod,
        GeoPoint point,
        Integer distanceToCustomerMeters,
        boolean outsideGeofence,
        Instant recordedAt,
        Instant reviewedAt,
        UUID reviewedBy) {

    public static final int MAX_PHOTOS = 5;

    public Proof {
        photoFileIds = photoFileIds == null ? List.of() : List.copyOf(photoFileIds);
        receivedBy = Texts.limited(receivedBy, 120);
        if (photoFileIds.size() > MAX_PHOTOS) {
            throw new InvalidDispatchException("At most %d photos per stop".formatted(MAX_PHOTOS));
        }
        if (returnedContainers < 0 || returnedContainers > 10_000) {
            throw new InvalidDispatchException("The returned containers are not a valid count");
        }
        if (amountCollectedCents < 0) {
            throw new InvalidDispatchException("The amount collected cannot be negative");
        }
        if (amountCollectedCents > 0 && paymentMethod == null) {
            throw new InvalidDispatchException("Say how the customer paid");
        }
    }
}
