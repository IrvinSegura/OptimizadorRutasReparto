package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.EtaShifted;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * A customer whose delivery time moved a lot hears the new one, right after tracking stores the estimate.
 */
@Component
class EtaShiftListener {

    private final CustomerNoticeService notices;
    private final NoticeDeliveryService delivery;

    EtaShiftListener(CustomerNoticeService notices, NoticeDeliveryService delivery) {
        this.notices = notices;
        this.delivery = delivery;
    }

    @Async
    @TransactionalEventListener
    void on(EtaShifted shift) {
        TenantContext.runAs(shift.organizationId(), () -> {
            if (notices.queueEtaChange(shift) > 0) {
                delivery.deliverDue();
            }
        });
    }
}
