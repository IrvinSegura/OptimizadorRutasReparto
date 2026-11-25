package com.irvinsegura.routeplanner.tracking.infrastructure.scheduling;

import com.irvinsegura.routeplanner.tracking.application.TrackingMaintenanceService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every instance runs it; creating a partition that exists or deleting points already gone does nothing.
 */
@Component
class TrackingMaintenanceJob {

    private final TrackingMaintenanceService maintenance;

    TrackingMaintenanceJob(TrackingMaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    @Scheduled(cron = "${routeplanner.tracking.maintenance-cron:0 30 3 * * *}")
    void run() {
        maintenance.maintain();
    }
}
