package com.irvinsegura.routeplanner.integrations.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.integrations.application.WebhookEvents.Outgoing;
import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.DeliveryNotFoundException;
import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.WebhookNotFoundException;
import com.irvinsegura.routeplanner.integrations.domain.model.WebhookSettings;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Delivery;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.DeliveryStatus;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Endpoint;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.EventType;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookRepository;
import com.irvinsegura.routeplanner.shared.crypto.SecretCipher;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.tracking.TrackingAlert;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The organization's webhook endpoints, their history, and the messages queued for them when something happens.
 * The organization must be bound.
 */
@Service
public class WebhookService {

    private static final String SWITCHED_OFF = "El webhook se desactivó antes de enviarlo";

    private final WebhookRepository webhooks;
    private final WebhookEvents events;
    private final WebhookDeliveryService delivery;
    private final SecretCipher cipher;
    private final WebhookSettings settings;
    private final JsonMapper json;
    private final TransactionTemplate transactions;
    private final Clock clock;

    WebhookService(WebhookRepository webhooks, WebhookEvents events, WebhookDeliveryService delivery,
            SecretCipher cipher, WebhookSettings settings, JsonMapper json,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.webhooks = webhooks;
        this.events = events;
        this.delivery = delivery;
        this.cipher = cipher;
        this.settings = settings;
        this.json = json;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<WebhookView> list() {
        Map<UUID, Delivery> latest = webhooks.latestDeliveries();
        return webhooks.list().stream().map(endpoint -> view(endpoint, latest.get(endpoint.id()))).toList();
    }

    /** A new endpoint; its signing secret is in the answer, and can be seen again only by rotating it. */
    @Transactional
    public CreatedWebhook create(String url, String description, Collection<String> eventTypes, UUID createdBy) {
        String secret = Webhooks.newSecret();
        Endpoint endpoint = Endpoint.create(Webhooks.checkedUrl(url, settings.allowHttp()), description,
                types(eventTypes), cipher.encrypt(secret), createdBy, clock.instant());
        webhooks.insert(endpoint);
        return new CreatedWebhook(view(endpoint, null), secret);
    }

    /** Switching one off fails what it had pending: it would be stale by the time it is switched on again. */
    @Transactional
    public WebhookView update(UUID id, String url, String description, Collection<String> eventTypes,
            boolean active) {
        Endpoint current = webhooks.find(id).orElseThrow(WebhookNotFoundException::new);
        Instant now = clock.instant();
        Endpoint changed = current.changed(Webhooks.checkedUrl(url, settings.allowHttp()), description,
                types(eventTypes), active, now);
        webhooks.update(changed);
        if (current.active() && !active) {
            webhooks.failPending(id, SWITCHED_OFF, now);
        }
        return view(changed, webhooks.latestDeliveries().get(id));
    }

    @Transactional
    public void delete(UUID id) {
        webhooks.find(id).orElseThrow(WebhookNotFoundException::new);
        webhooks.delete(id);
    }

    /** A new signing secret; the old one stops being used at once. */
    @Transactional
    public String rotateSecret(UUID id) {
        Endpoint current = webhooks.find(id).orElseThrow(WebhookNotFoundException::new);
        String secret = Webhooks.newSecret();
        webhooks.update(current.withSecret(cipher.encrypt(secret), clock.instant()));
        return secret;
    }

    /** Sends a ping now, even to an endpoint that is switched off, and answers how it went. */
    public DeliveryView test(UUID id) {
        Delivery queued = transactions.execute(status -> {
            Endpoint endpoint = webhooks.find(id).orElseThrow(WebhookNotFoundException::new);
            Delivery ping = delivery(endpoint, WebhookEvents.ping(), clock.instant());
            webhooks.queue(ping);
            return ping;
        });
        return sendNow(queued.id());
    }

    @Transactional(readOnly = true)
    public PageResult<DeliveryView> deliveries(UUID endpointId, int page, int size) {
        webhooks.find(endpointId).orElseThrow(WebhookNotFoundException::new);
        return webhooks.deliveries(endpointId, page, size).map(WebhookService::view);
    }

    /** Sends a delivery once more, now, whatever happened to it before. */
    public DeliveryView retry(UUID deliveryId) {
        transactions.executeWithoutResult(status -> {
            Delivery found = webhooks.findDelivery(deliveryId).orElseThrow(DeliveryNotFoundException::new);
            if (found.status() != DeliveryStatus.PENDING) {
                webhooks.requeue(deliveryId, clock.instant());
            }
        });
        return sendNow(deliveryId);
    }

    /**
     * Queues the messages an event gives for every endpoint that listens to them.
     *
     * @return how many deliveries were queued
     */
    @Transactional
    public int queueFor(DispatchEvent event) {
        Set<EventType> types = WebhookEvents.typesOf(event);
        return types.isEmpty() || !anyoneListens(types) ? 0 : queue(events.from(event));
    }

    @Transactional
    public int queueFor(TrackingAlert alert) {
        Set<EventType> types = WebhookEvents.typesOf(alert);
        return types.isEmpty() || !anyoneListens(types) ? 0 : queue(events.from(alert));
    }

    private boolean anyoneListens(Set<EventType> types) {
        return types.stream().anyMatch(type -> !webhooks.subscribedTo(type).isEmpty());
    }

    private int queue(List<Outgoing> outgoing) {
        Instant now = clock.instant();
        int queued = 0;
        for (Outgoing message : outgoing) {
            for (Endpoint endpoint : webhooks.subscribedTo(message.type())) {
                queued += webhooks.queue(delivery(endpoint, message, now)) ? 1 : 0;
            }
        }
        return queued;
    }

    private DeliveryView sendNow(UUID deliveryId) {
        delivery.deliverNow(deliveryId);
        return transactions.execute(status -> webhooks.findDelivery(deliveryId).map(WebhookService::view)
                .orElseThrow(DeliveryNotFoundException::new));
    }

    // The body every receiver gets: the message's id and type, when it was made, and its data
    private Delivery delivery(Endpoint endpoint, Outgoing message, Instant now) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", message.eventId());
        body.put("type", message.type().value());
        body.put("createdAt", now);
        body.put("data", message.data());
        return Delivery.queue(endpoint.id(), message.eventId(), message.type(), json.writeValueAsString(body), now);
    }

    private static Set<EventType> types(Collection<String> values) {
        return values == null ? Set.of() : Set.copyOf(values.stream().map(EventType::of).toList());
    }

    private static WebhookView view(Endpoint endpoint, Delivery latest) {
        return new WebhookView(endpoint.id(), endpoint.url().toString(), endpoint.description(),
                endpoint.events().stream().map(EventType::value).sorted().toList(), endpoint.active(),
                endpoint.createdAt(), latest == null ? null : view(latest));
    }

    private static DeliveryView view(Delivery delivery) {
        return new DeliveryView(delivery.id(), delivery.eventId(), delivery.eventType().value(),
                delivery.status().name(), delivery.attempts(), delivery.nextAttemptAt(), delivery.responseStatus(),
                delivery.lastError(), delivery.createdAt(), delivery.deliveredAt(), delivery.payload());
    }

    /** @param latestDelivery the last thing sent to it, null if nothing was */
    public record WebhookView(UUID id, String url, String description, List<String> events, boolean active,
            Instant createdAt, DeliveryView latestDelivery) {
    }

    /** @param secret the signing secret: shown this once */
    public record CreatedWebhook(WebhookView webhook, String secret) {
    }

    /**
     * @param status PENDING, SUCCEEDED or FAILED
     * @param nextAttemptAt only while pending
     * @param responseStatus what the endpoint answered last time; null when it did not answer
     * @param payload the body, as sent
     */
    public record DeliveryView(UUID id, UUID eventId, String eventType, String status, int attempts,
            Instant nextAttemptAt, Integer responseStatus, String lastError, Instant createdAt, Instant deliveredAt,
            String payload) {
    }
}
