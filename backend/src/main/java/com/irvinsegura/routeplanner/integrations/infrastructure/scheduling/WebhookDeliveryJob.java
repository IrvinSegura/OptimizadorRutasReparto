package com.irvinsegura.routeplanner.integrations.infrastructure.scheduling;

import com.irvinsegura.routeplanner.integrations.application.WebhookDeliveryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries, and anything a crash left queued; new webhooks go out at once from the listener that queues them. Every
 * instance runs it: claiming a delivery leases it, so two instances never send the same one.
 */
@Component
class WebhookDeliveryJob {

    private final WebhookDeliveryService delivery;

    WebhookDeliveryJob(WebhookDeliveryService delivery) {
        this.delivery = delivery;
    }

    @Scheduled(fixedDelayString = "${routeplanner.integrations.webhooks.delivery-interval:30s}", initialDelay = 25_000)
    void deliver() {
        delivery.deliverDueEverywhere();
    }

    @Scheduled(cron = "${routeplanner.integrations.webhooks.cleanup-cron:0 50 3 * * *}")
    void cleanUp() {
        delivery.cleanUpEverywhere();
    }
}
