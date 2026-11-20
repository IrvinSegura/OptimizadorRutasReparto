package com.irvinsegura.routeplanner.analytics;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What other modules may read of the demand forecast, e.g. to fill in the order a sales rep takes with what the
 * store usually asks for. The organization must be bound.
 */
public interface DemandForecasts {

    /**
     * What each place will probably order on the day, from its recent orders. Places that are not expected that day
     * are left out, whether or not they already ordered.
     */
    Map<UUID, ExpectedOrder> expected(LocalDate date, Collection<UUID> locationIds);

    /**
     * Every place expected to order on the day, e.g. to send each one its suggested order. Places whose suggestion
     * the office dismissed for that day are left out; places that already ordered are not.
     */
    Map<UUID, ExpectedOrder> expectedAll(LocalDate date);

    /**
     * @param quantities per capacity dimension of the organization, in base units
     * @param method WEEKDAY (its habit on this weekday) or INTERMITTENT (it orders every so many days)
     * @param confidence HIGH, MEDIUM or LOW
     */
    record ExpectedOrder(UUID locationId, List<Long> quantities, String method, String confidence) {

        public ExpectedOrder {
            quantities = List.copyOf(quantities);
        }
    }
}
