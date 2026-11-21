package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a change that locks routes after asking the routing engine, outside any transaction, for the legs it will
 * need. Inside the lock the travel matrix then comes from the leg cache, so a slow engine never keeps a driver's
 * actions waiting on the route nor holds a database connection.
 */
@Component
class LegsFirst {

    private static final Logger log = LoggerFactory.getLogger(LegsFirst.class);

    private final TravelMatrixProvider travel;
    private final TransactionTemplate reads;
    private final TransactionTemplate writes;

    LegsFirst(TravelMatrixProvider travel, PlatformTransactionManager transactionManager) {
        this.travel = travel;
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setReadOnly(true);
        this.writes = new TransactionTemplate(transactionManager);
    }

    /**
     * @param places read in a read-only transaction: the places whose legs the change will use
     * @param change the locking change, in its own transaction; it reads the routes again and checks they did not
     *               change, so places read before are only a hint
     */
    <T> T run(Supplier<List<GeoPoint>> places, Supplier<T> change) {
        try {
            List<GeoPoint> needed = reads.execute(status -> places.get());
            if (needed != null && needed.size() > 1) {
                travel.matrix(needed);
            }
        } catch (RuntimeException e) {
            // The change itself reports a missing route or an engine that is down
            log.debug("Could not ask for the legs before locking: {}", e.getMessage());
        }
        return writes.execute(status -> change.get());
    }
}
