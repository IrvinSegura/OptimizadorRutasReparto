package com.irvinsegura.routeplanner.integrations.domain.port;

import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Delivery;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Endpoint;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.EventType;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The organization's webhook endpoints and what was sent to them. The organization must be bound. Endpoint secrets
 * go in and come out encrypted.
 */
public interface WebhookRepository {

    void insert(Endpoint endpoint);

    void update(Endpoint endpoint);

    void delete(UUID id);

    Optional<Endpoint> find(UUID id);

    /** Oldest first. */
    List<Endpoint> list();

    /** The active endpoints that hear about this kind of event. */
    List<Endpoint> subscribedTo(EventType type);

    /** Queues a delivery unless the endpoint already has one for the same event; true if it was queued. */
    boolean queue(Delivery delivery);

    /**
     * A due delivery with where it goes and the secret to sign it with.
     *
     * @param secret encrypted
     */
    record Due(Delivery delivery, String url, String secret) {
    }

    /**
     * Takes up to {@code limit} due deliveries of active endpoints and leases them until {@code leaseUntil}, so
     * another instance leaves them alone while they are sent.
     */
    List<Due> claimDue(Instant now, Instant leaseUntil, int limit);

    /** Takes one pending delivery to send right away, wherever its turn is; empty if it is not pending. */
    Optional<Due> claim(UUID deliveryId, Instant now, Instant leaseUntil);

    void markSucceeded(UUID id, int attempts, int responseStatus, Instant at);

    void markRetry(UUID id, int attempts, Instant nextAttemptAt, Integer responseStatus, String error, Instant at);

    void markFailed(UUID id, int attempts, Integer responseStatus, String error, Instant at);

    /** Pending again, to be tried at once. */
    void requeue(UUID id, Instant at);

    /** Fails the endpoint's pending deliveries, e.g. when it is switched off. */
    int failPending(UUID endpointId, String error, Instant at);

    Optional<Delivery> findDelivery(UUID id);

    /** Newest first. */
    PageResult<Delivery> deliveries(UUID endpointId, int page, int size);

    /** The latest delivery of each endpoint, for the list. */
    Map<UUID, Delivery> latestDeliveries();

    /** Forgets the deliveries that finished before then; returns how many. */
    int deleteFinishedBefore(Instant cutoff);
}
