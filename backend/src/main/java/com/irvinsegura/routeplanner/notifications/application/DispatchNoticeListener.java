package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Customers hear about their stop as soon as dispatch commits a change, and the dispatchers get an alert for a failed
 * stop or a delivery recorded away from the customer. Runs after dispatch commits; the organization is bound before
 * any transaction. A crash before the end leaves the event to be handled again on restart, which queues nothing twice.
 */
@Component
class DispatchNoticeListener {

    private final CustomerNoticeService notices;
    private final NoticeDeliveryService delivery;
    private final AlertService alerts;

    DispatchNoticeListener(CustomerNoticeService notices, NoticeDeliveryService delivery, AlertService alerts) {
        this.notices = notices;
        this.delivery = delivery;
        this.alerts = alerts;
    }

    @Async
    @TransactionalEventListener
    void on(DispatchEvent event) {
        TenantContext.runAs(event.organizationId(), () -> {
            int forDispatchers = alerts.raiseFor(event);
            if (notices.queueFor(event) + forDispatchers > 0) {
                // Right away rather than at the job's next round: "the truck is coming" is only useful on time
                delivery.deliverDue();
            }
        });
    }
}
