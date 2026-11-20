package com.irvinsegura.routeplanner.analytics.infrastructure.scheduling;

import com.irvinsegura.routeplanner.analytics.application.FactRefresher;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Makes up for refreshes the live listener missed. Every night it builds yesterday and today again (and drops routes
 * that went away with a withdrawn plan); a while after starting it builds the routes of the last year that have no
 * facts yet, such as those finished before reports existed. Every route is its own transaction, so a long backfill
 * never holds a lock for long. Running it twice only repeats the same facts.
 */
@Component
class FactRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(FactRefreshJob.class);

    private final FactRefresher refresher;
    private final Organizations organizations;
    private final Clock clock;
    private final int backfillDays;

    FactRefreshJob(FactRefresher refresher, Organizations organizations, Clock clock,
            @Value("${routeplanner.analytics.backfill-days:365}") int backfillDays) {
        this.refresher = refresher;
        this.organizations = organizations;
        this.clock = clock;
        this.backfillDays = backfillDays;
    }

    @Scheduled(cron = "${routeplanner.analytics.refresh-cron:0 40 2 * * *}")
    void nightly() {
        forEachOrganization("refresh the last days of", today -> refresher.routesOf(today.minusDays(2), today));
    }

    @Scheduled(initialDelayString = "${routeplanner.analytics.backfill-delay:2m}", fixedDelay = Long.MAX_VALUE)
    void backfill() {
        forEachOrganization("build the missing report facts of",
                today -> refresher.missingRoutesOf(today.minusDays(backfillDays), today));
    }

    // Tomorrow is included: a plan published for tomorrow already has its routes
    private void forEachOrganization(String what, Function<LocalDate, List<UUID>> routesOf) {
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        for (UUID organizationId : organizations.allIds()) {
            try {
                TenantContext.runAs(organizationId, () -> {
                    List<UUID> routes = routesOf.apply(tomorrow);
                    routes.forEach(refresher::refreshRoute);
                    if (!routes.isEmpty()) {
                        log.info("Report facts: {} routes built for organization {}", routes.size(), organizationId);
                    }
                });
            } catch (RuntimeException e) {
                log.warn("Could not {} organization {}", what, organizationId, e);
            }
        }
    }
}
