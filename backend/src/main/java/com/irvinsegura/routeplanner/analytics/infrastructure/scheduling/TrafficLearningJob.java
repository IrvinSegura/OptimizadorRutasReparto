package com.irvinsegura.routeplanner.analytics.infrastructure.scheduling;

import com.irvinsegura.routeplanner.analytics.application.TrafficLearningService;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every night, after the report facts: keeps the legs of the last two days (routes the live listener missed, or that
 * the routing engine could not estimate then) and learns the traffic factors again.
 */
@Component
class TrafficLearningJob {

    private static final Logger log = LoggerFactory.getLogger(TrafficLearningJob.class);

    private final TrafficLearningService learning;
    private final Organizations organizations;
    private final Clock clock;

    TrafficLearningJob(TrafficLearningService learning, Organizations organizations, Clock clock) {
        this.learning = learning;
        this.organizations = organizations;
        this.clock = clock;
    }

    @Scheduled(cron = "${routeplanner.analytics.traffic-cron:0 10 3 * * *}")
    void nightly() {
        LocalDate today = LocalDate.now(clock);
        for (UUID organizationId : organizations.allIds()) {
            try {
                TenantContext.runAs(organizationId, () -> {
                    learning.observeDays(today.minusDays(2), today);
                    learning.learn();
                });
            } catch (RuntimeException e) {
                log.warn("Could not learn the traffic of organization {}", organizationId, e);
            }
        }
    }
}
