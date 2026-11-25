package com.irvinsegura.routeplanner.sales.infrastructure.scheduling;

import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.sales.application.AutoOrderService;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends each organization's suggested orders once its time to send comes. Every instance runs it: the day's round is
 * claimed in the database, so only one sends it.
 */
@Component
class AutoOrderJob {

    private static final Logger log = LoggerFactory.getLogger(AutoOrderJob.class);

    private final AutoOrderService autoOrders;
    private final Organizations organizations;

    AutoOrderJob(AutoOrderService autoOrders, Organizations organizations) {
        this.autoOrders = autoOrders;
        this.organizations = organizations;
    }

    @Scheduled(fixedDelayString = "${routeplanner.sales.auto-order-interval:5m}", initialDelay = 60_000)
    void run() {
        for (UUID organizationId : organizations.allIds()) {
            try {
                int sent = TenantContext.callAs(organizationId, autoOrders::sendDue);
                if (sent > 0) {
                    log.info("Sent {} suggested orders for organization {}", sent, organizationId);
                }
            } catch (RuntimeException e) {
                log.warn("Sending the suggested orders of organization {} failed", organizationId, e);
            }
        }
    }
}
