package com.irvinsegura.routeplanner.integrations.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.TrackingAlert;
import java.util.UUID;
import java.util.function.IntSupplier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Queues the webhooks an event gives once its module commits, and sends them right away: a sale waiting in a point of
 * sale wants to hear of its delivery now, not at the job's next round. A crash before the end leaves the event to be
 * handled again on restart, which queues nothing twice.
 */
@Component
class WebhookEventListener {

    private final WebhookService webhooks;
    private final WebhookDeliveryService delivery;

    WebhookEventListener(WebhookService webhooks, WebhookDeliveryService delivery) {
        this.webhooks = webhooks;
        this.delivery = delivery;
    }

    @Async
    @TransactionalEventListener
    void on(DispatchEvent event) {
        queueAndSend(event.organizationId(), () -> webhooks.queueFor(event));
    }

    @Async
    @TransactionalEventListener
    void on(TrackingAlert alert) {
        queueAndSend(alert.organizationId(), () -> webhooks.queueFor(alert));
    }

    private void queueAndSend(UUID organizationId, IntSupplier queue) {
        TenantContext.runAs(organizationId, () -> {
            if (queue.getAsInt() > 0) {
                delivery.deliverDue();
            }
        });
    }
}
