package com.irvinsegura.routeplanner.notifications.infrastructure.scheduling;

import com.irvinsegura.routeplanner.notifications.application.NoticeDeliveryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries and anything a crash left queued. New notices go out at once from the listener that queues them. Every
 * instance runs it: claiming a notice leases it, so two instances never send the same one.
 */
@Component
class NoticeDeliveryJob {

    private final NoticeDeliveryService delivery;

    NoticeDeliveryJob(NoticeDeliveryService delivery) {
        this.delivery = delivery;
    }

    @Scheduled(fixedDelayString = "${routeplanner.notifications.delivery-interval:30s}", initialDelay = 20_000)
    void run() {
        delivery.deliverDueEverywhere();
    }
}
