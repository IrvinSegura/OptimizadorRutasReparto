package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DeliveryRating;
import com.irvinsegura.routeplanner.notifications.domain.model.TrackingLink;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Tracking links and the ratings customers give through them.
 */
public interface CustomerFeedbackRepository {

    /**
     * The stop's link, token decrypted. The organization must be bound.
     */
    Optional<TrackingLink> linkOfStop(UUID stopId);

    /**
     * The links of those stops that have one, tokens decrypted. The organization must be bound.
     */
    List<TrackingLink> linksOfStops(Collection<UUID> stopIds);

    /**
     * Saves a new link unless the stop has one already, then returns the stop's link. The organization must be
     * bound.
     */
    TrackingLink saveLinkIfAbsent(TrackingLink link);

    /**
     * The organization a token belongs to. Works with no organization bound: the public page sends only the token.
     */
    Optional<UUID> organizationOfToken(String token);

    /**
     * The link with that token. The organization must be bound.
     */
    Optional<TrackingLink> linkOfToken(String token);

    /**
     * @return false if the stop was already rated
     */
    boolean rate(DeliveryRating rating);

    Optional<DeliveryRating> ratingOf(UUID stopId);

    List<DeliveryRating> ratingsOn(LocalDate date);

    /** Ratings of stops served between two days, both included. */
    List<DeliveryRating> ratingsBetween(LocalDate from, LocalDate to);

    void saveRequest(CustomerRequest request);

    /** What the customer asked about the stop, oldest first. */
    List<CustomerRequest> requestsOf(UUID stopId);

    Optional<CustomerRequest> findRequest(UUID id);

    /** What customers asked about the deliveries of those days, both included, newest first. */
    List<CustomerRequest> requestsBetween(LocalDate from, LocalDate to);

    /** Those that exist, by id. */
    Map<UUID, CustomerRequest> requests(Collection<UUID> ids);

    /**
     * @return false if the request had an answer already, which is then kept
     */
    boolean saveReply(CustomerRequest request);

    /**
     * The customer of that place no longer wants notices on the channel.
     *
     * @param channel EMAIL or WHATSAPP
     * @return false if they had already opted out
     */
    boolean optOut(UUID locationId, String channel, Instant now);

    boolean optedOut(UUID locationId, String channel);
}
