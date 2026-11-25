package com.irvinsegura.routeplanner.tracking.application;

import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.domain.port.TrackingRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps GPS points only as long as each organization chose, and the monthly partitions that hold them ready ahead of
 * time. Months nobody may keep any longer are dropped whole; inside the retention each organization's older points
 * are deleted with its own scope bound.
 */
@Service
public class TrackingMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(TrackingMaintenanceService.class);

    // This month and the next two always exist, so a missed run or two never leaves points without a partition
    private static final int MONTHS_AHEAD = 2;
    // The longest retention an organization can choose, plus a day of margin
    private static final Duration LONGEST_RETENTION = Duration.ofDays(366);

    private final TrackingRepository tracking;
    private final Organizations organizations;
    private final TransactionTemplate transactions;
    private final Clock clock;

    TrackingMaintenanceService(TrackingRepository tracking, Organizations organizations,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.tracking = tracking;
        this.organizations = organizations;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public void maintain() {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        transactions.executeWithoutResult(status -> {
            for (int ahead = 0; ahead <= MONTHS_AHEAD; ahead++) {
                tracking.ensurePartition(today.plusMonths(ahead).withDayOfMonth(1));
            }
            int dropped = tracking.dropPartitionsBefore(today.minusDays(LONGEST_RETENTION.toDays()));
            if (dropped > 0) {
                log.info("Dropped {} months of GPS points", dropped);
            }
        });
        for (UUID organizationId : organizations.allIds()) {
            int deleted = TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
                int days = organizations.operatingSettings(organizationId).locationRetentionDays();
                return tracking.deleteBefore(now.minus(Duration.ofDays(days)));
            }));
            if (deleted > 0) {
                log.info("Deleted {} GPS points of organization {} past its retention", deleted, organizationId);
            }
        }
    }
}
