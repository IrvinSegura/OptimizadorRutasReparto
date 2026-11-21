package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.util.UUID;

/**
 * Wishes the planner tries to honor but may break when it must: who delivers and at what hours.
 *
 * @param preferredDriverId the driver the place knows, null for anyone
 * @param preferredWindow the hours the place would rather receive, inside its windows; null for any time
 */
public record DeliveryPreferences(UUID preferredDriverId, TimeWindow preferredWindow) {

    public static final DeliveryPreferences NONE = new DeliveryPreferences(null, null);
}
