package com.irvinsegura.routeplanner.geo.infrastructure.scheduling;

import com.irvinsegura.routeplanner.geo.application.TravelService;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the leg cache to the places still visited: legs older than the retention are asked to the engine again the
 * next time they are needed. Every instance runs it; the delete is idempotent.
 */
@Component
class LegCacheCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(LegCacheCleanupJob.class);

    private final TravelService travel;
    private final Clock clock;
    private final Duration retention;

    LegCacheCleanupJob(TravelService travel, Clock clock,
            @Value("${routeplanner.geo.leg-cache-retention:180d}") Duration retention) {
        this.travel = travel;
        this.clock = clock;
        this.retention = retention;
    }

    @Scheduled(cron = "${routeplanner.geo.leg-cache-cleanup-cron:0 45 3 * * *}")
    void run() {
        int deleted = travel.forgetLegsComputedBefore(clock.instant().minus(retention));
        log.info("Forgot {} cached legs older than {}", deleted, retention);
    }
}
