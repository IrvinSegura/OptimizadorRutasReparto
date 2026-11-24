package com.irvinsegura.routeplanner.orders;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An order as planning needs it. Where and when the location receives comes from the customers module.
 *
 * @param kind DELIVERY, PICKUP or DELIVERY_AND_RETURN
 * @param priority NORMAL, HIGH or MUST_DELIVER
 * @param demand what is delivered, per capacity dimension of the organization in base units
 * @param pickup what is collected, aligned like {@code demand}
 * @param window hours specific to this order; null means the location's windows for the day
 * @param planned whether it is already on a published plan
 */
public record PlannableOrder(
        UUID orderId,
        String externalRef,
        UUID customerId,
        UUID locationId,
        LocalDate serviceDate,
        String kind,
        String priority,
        List<Long> demand,
        List<Long> pickup,
        TimeWindow window,
        Set<VehicleSkill> requiredSkills,
        Long amountDueCents,
        String notes,
        boolean planned) {

    public PlannableOrder {
        demand = List.copyOf(demand);
        pickup = List.copyOf(pickup);
        requiredSkills = Set.copyOf(requiredSkills);
    }
}
