package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderPriority;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * An order as the panel shows it, with whose it is and where it goes.
 *
 * @param demand per capacity dimension of the organization, in base units (g, cm3, pieces)
 * @param windowOpens with {@code windowCloses}, hours specific to this order; null uses the location's
 * @param version send it back when editing, so a change made meanwhile by someone else is not overwritten
 */
public record OrderView(
        UUID id,
        String externalRef,
        UUID customerId,
        String customerCode,
        String customerName,
        UUID locationId,
        String locationLabel,
        String address,
        Double latitude,
        Double longitude,
        LocalDate serviceDate,
        OrderKind kind,
        OrderPriority priority,
        List<Long> demand,
        List<Long> pickup,
        LocalTime windowOpens,
        LocalTime windowCloses,
        Set<VehicleSkill> requiredSkills,
        Long amountDueCents,
        String currency,
        String notes,
        OrderStatus status,
        int version) {

    static OrderView of(Order order, LocationDetails location) {
        return new OrderView(order.id(), order.externalRef(), order.customerId(),
                location == null ? null : location.customerCode(), location == null ? null : location.customerName(),
                order.locationId(), location == null ? null : location.label(),
                location == null ? null : location.address(),
                location == null || location.point() == null ? null : location.point().latitude(),
                location == null || location.point() == null ? null : location.point().longitude(),
                order.serviceDate(), order.kind(), order.priority(), order.demand(), order.pickup(),
                order.window() == null ? null : order.window().opens(),
                order.window() == null ? null : order.window().closes(), new TreeSet<>(order.requiredSkills()),
                order.amountDueCents(), order.currency(), order.notes(), order.status(), order.version());
    }
}
