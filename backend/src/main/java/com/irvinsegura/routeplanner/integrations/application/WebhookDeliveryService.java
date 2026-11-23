package com.irvinsegura.routeplanner.integrations.application;

import com.irvinsegura.routeplanner.integrations.domain.model.WebhookSettings;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.Delivery;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookRepository;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookRepository.Due;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookSender;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookSender.SendFailedException;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.crypto.SecretCipher;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the webhook deliveries that are due. Rows are claimed in a short transaction and the endpoints are called
 * outside it, so a slow receiver never holds a database connection. Any answer but 2xx, or none, is tried again with
 * growing waits until they run out. The organization must be bound, except for the "everywhere" rounds.
 */
@Service
public class WebhookDeliveryService {

    public static final String ID_HEADER = "X-Webhook-Id";
    public static final String EVENT_HEADER = "X-Webhook-Event";
    public static final String SIGNATURE_HEADER = "X-Webhook-Signature";

    static final int BATCH = 20;
    private static final String USER_AGENT = "RoutePlanner-Webhooks/1";
    // Longer than any send takes (the sender gives up sooner): another instance leaves a claimed delivery alone
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Logger log = LoggerFactory.getLogger(WebhookDeliveryService.class);

    private final WebhookRepository webhooks;
    private final WebhookSender sender;
    private final SecretCipher cipher;
    private final Organizations organizations;
    private final WebhookSettings settings;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final MeterRegistry meters;

    WebhookDeliveryService(WebhookRepository webhooks, WebhookSender sender, SecretCipher cipher,
            Organizations organizations, WebhookSettings settings, PlatformTransactionManager transactionManager,
            Clock clock, MeterRegistry meters) {
        this.webhooks = webhooks;
        this.sender = sender;
        this.cipher = cipher;
        this.organizations = organizations;
        this.settings = settings;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.meters = meters;
    }

    /** Every organization's due deliveries; one organization's trouble does not stop the rest. */
    public void deliverDueEverywhere() {
        forEachOrganization("Delivering the webhooks", this::deliverDue);
    }

    /** Forgets old finished deliveries everywhere. */
    public void cleanUpEverywhere() {
        forEachOrganization("Cleaning up the webhook history", () -> transactions.executeWithoutResult(
                status -> webhooks.deleteFinishedBefore(clock.instant().minus(settings.retention()))));
    }

    /**
     * The bound organization's due deliveries.
     *
     * @return how many were answered with 2xx
     */
    public int deliverDue() {
        int delivered = 0;
        while (true) {
            Instant now = clock.instant();
            List<Due> due = transactions.execute(status -> webhooks.claimDue(now, now.plus(LEASE), BATCH));
            if (due == null || due.isEmpty()) {
                return delivered;
            }
            for (Due delivery : due) {
                delivered += send(delivery) ? 1 : 0;
            }
            if (due.size() < BATCH) {
                return delivered;
            }
        }
    }

    /** Sends one pending delivery now, whatever its turn; empty if it is not pending (e.g. another instance has it). */
    public Optional<Delivery> deliverNow(UUID deliveryId) {
        Instant now = clock.instant();
        Optional<Due> claimed = transactions.execute(status -> webhooks.claim(deliveryId, now, now.plus(LEASE)));
        if (claimed == null || claimed.isEmpty()) {
            return Optional.empty();
        }
        send(claimed.get());
        return transactions.execute(status -> webhooks.findDelivery(deliveryId));
    }

    private boolean send(Due due) {
        Delivery delivery = due.delivery();
        int attempts = delivery.attempts() + 1;
        try {
            Map<String, String> headers = Map.of(
                    "Content-Type", "application/json",
                    "User-Agent", USER_AGENT,
                    ID_HEADER, delivery.eventId().toString(),
                    EVENT_HEADER, delivery.eventType().value(),
                    SIGNATURE_HEADER, Webhooks.signature(cipher.decrypt(due.secret()), clock.instant(),
                            delivery.payload()));
            int status = sender.post(URI.create(due.url()), headers, delivery.payload());
            if (status >= 200 && status < 300) {
                transactions.executeWithoutResult(tx -> webhooks.markSucceeded(delivery.id(), attempts, status,
                        clock.instant()));
                count("delivered");
                return true;
            }
            fail(delivery, attempts, status, "Answered " + status, true);
        } catch (SendFailedException e) {
            fail(delivery, attempts, null, e.getMessage(), e.retryable());
        } catch (RuntimeException e) {
            log.warn("Sending webhook delivery {} failed unexpectedly", delivery.id(), e);
            fail(delivery, attempts, null, e.getClass().getSimpleName(), true);
        }
        return false;
    }

    private void fail(Delivery delivery, int attempts, Integer status, String error, boolean retryable) {
        Instant now = clock.instant();
        String reason = Webhooks.shortError(error);
        Optional<Instant> retry = retryable ? Webhooks.retryAfter(attempts, now) : Optional.empty();
        transactions.executeWithoutResult(tx -> retry.ifPresentOrElse(
                next -> webhooks.markRetry(delivery.id(), attempts, next, status, reason, now),
                () -> webhooks.markFailed(delivery.id(), attempts, status, reason, now)));
        count(retry.isPresent() ? "retry" : "failed");
    }

    /** {@code routeplanner.webhooks.deliveries{outcome}}. */
    private void count(String outcome) {
        Counter.builder("routeplanner.webhooks.deliveries")
                .description("Webhook delivery attempts by outcome")
                .tag("outcome", outcome)
                .register(meters)
                .increment();
    }

    private void forEachOrganization(String what, Runnable action) {
        for (UUID organizationId : organizations.allIds()) {
            try {
                TenantContext.runAs(organizationId, action);
            } catch (RuntimeException e) {
                log.warn("{} of organization {} failed", what, organizationId, e);
            }
        }
    }
}
