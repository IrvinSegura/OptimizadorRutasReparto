package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.TrackingAlert;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Late stops and detours tracking notices become alerts in the panel, and reach the dispatcher's WhatsApp or email
 * when the organization gave one.
 */
@Component
class TrackingAlertListener {

    private final AlertService alerts;
    private final NoticeDeliveryService delivery;

    TrackingAlertListener(AlertService alerts, NoticeDeliveryService delivery) {
        this.alerts = alerts;
        this.delivery = delivery;
    }

    @Async
    @TransactionalEventListener
    void on(TrackingAlert alert) {
        TenantContext.runAs(alert.organizationId(), () -> {
            if (alerts.raiseFor(alert) > 0) {
                delivery.deliverDue();
            }
        });
    }
}
