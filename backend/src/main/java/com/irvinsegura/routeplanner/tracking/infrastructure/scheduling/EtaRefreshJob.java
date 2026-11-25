package com.irvinsegura.routeplanner.tracking.infrastructure.scheduling;

import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.application.TrackingService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps arrival estimates moving while phones are silent: without it the last estimate (and what the customer and
 * the driver read) would stay in the past until the next GPS point. Every instance runs it; estimating a route twice
 * only repeats the same answer.
 */
@Component
class EtaRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(EtaRefreshJob.class);

    private final TrackingService tracking;
    private final Organizations organizations;

    EtaRefreshJob(TrackingService tracking, Organizations organizations) {
        this.tracking = tracking;
        this.organizations = organizations;
    }

    @Scheduled(fixedDelayString = "${routeplanner.tracking.eta-refresh-delay:60s}",
            initialDelayString = "${routeplanner.tracking.eta-refresh-delay:60s}")
    void run() {
        for (UUID organizationId : organizations.allIds()) {
            try {
                TenantContext.runAs(organizationId, tracking::refreshDueEtas);
            } catch (RuntimeException e) {
                // One organization's failure (its routing engine call, say) must not hold up the others
                log.warn("Could not refresh the arrival estimates of organization {}", organizationId, e);
            }
        }
    }
}
