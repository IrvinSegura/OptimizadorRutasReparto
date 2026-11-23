package com.irvinsegura.routeplanner.notifications.application.portal;

import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the public pages (the customer's tracking page) answer with.
 */
public final class PortalViews {

    private PortalViews() {
    }

    /**
     * What the customer sees on the tracking page: their own stop only, never another customer's.
     *
     * @param status the stop's: PENDING, ARRIVED, SKIPPED, DELIVERED, PARTIALLY_DELIVERED or FAILED
     * @param routeStatus ASSIGNED, STARTED or COMPLETED
     * @param serviceDate the day the delivery is planned for
     * @param stopsBefore deliveries still to make before this one, while the route runs
     * @param next the truck is coming here now
     * @param eta the current estimate, or the planned time until the truck moves
     * @param vehicle where the truck is, only while it is coming here
     * @param driverName the driver's first name
     * @param canRate the delivery is done and not rated yet
     * @param rating what the customer said, once rated
     * @param contactPhone the organization's phone to call; null when it has none
     * @param requests what the customer already asked about this delivery, oldest first
     * @param canRequest the customer may still say they will not be there, ask for another day or give instructions
     * @param canReport the delivery is done and the customer may report a problem with it
     * @param unsubscribed the customer asked not to get these emails
     * @param otherVisits the customer's other deliveries with a link that still works, latest first
     * @param brandColor the organization's color (#rrggbb), or null for the platform's blue
     * @param logoUrl a link to the organization's logo that expires within the hour, or null without one
     */
    public record PublicStopView(String organizationName, String customerName, String address, String status,
            String routeStatus, LocalDate serviceDate, String timeZone, int stopsBefore, boolean next, Instant eta,
            List<TimeWindow> windows, Instant arrivedAt, Instant completedAt, GeoPoint destination, PublicVehicle vehicle, String driverName,
            List<String> orderRefs, boolean canRate, PublicRating rating, PublicReceipt receipt, String contactPhone,
            List<PublicRequest> requests, boolean canRequest, boolean canReport, boolean unsubscribed,
            List<PublicVisit> otherVisits, String failureReason, boolean canReschedule, String brandColor,
            URI logoUrl) {
    }

    /**
     * Another delivery to the same place, to open from the page: the same customer, so it shows nothing new.
     *
     * @param token the link of that delivery
     * @param status as {@link PublicStopView#status()}; cancelled visits are not listed
     * @param time the planned arrival while it is to come, when it ended once done
     */
    public record PublicVisit(String token, LocalDate serviceDate, String status, Instant time,
            List<String> orderRefs) {
    }

    /**
     * @param kind NOT_AVAILABLE, RESCHEDULE, INSTRUCTIONS or PROBLEM
     */
    public record PublicRequest(String kind, String message, LocalDate preferredDate, Instant createdAt,
            String reply, Instant repliedAt) {

        static PublicRequest of(CustomerRequest request) {
            return new PublicRequest(request.kind().name(), request.message(), request.preferredDate(),
                    request.createdAt(), request.reply(), request.repliedAt());
        }
    }

    /**
     * The receipt of a delivered stop, as the customer sees it.
     *
     * @param quantities what the stop delivered, in base units (g, cm3, pcs) of each dimension
     * @param signatureUrl and {@code photoUrls} work for a few minutes; the page reads them again when it reloads
     */
    public record PublicReceipt(String receivedBy, Instant recordedAt, long amountDueCents, long amountCollectedCents,
            String paymentMethod, String currency, int returnedContainers, List<PublicQuantity> quantities,
            List<PublicOrder> orders, URI signatureUrl, List<URI> photoUrls) {
    }

    /**
     * @param dimension WEIGHT, VOLUME, BOXES, PALLETS or UNITS
     */
    public record PublicQuantity(String dimension, long value) {
    }

    /**
     * @param outcome DELIVERED, PARTIALLY_DELIVERED or REJECTED; null if the driver did not mark it
     */
    public record PublicOrder(String reference, String outcome, String reason) {
    }

    public record PublicVehicle(GeoPoint point, Double heading, Instant recordedAt) {
    }

    public record PublicRating(int score, String comment, Instant createdAt) {
    }

    /**
     * Where a public link points, for the page's live updates.
     */
    public record ResolvedLink(UUID organizationId, UUID stopId, UUID routeId) {
    }
}
