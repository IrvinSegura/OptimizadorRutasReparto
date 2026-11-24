package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.orders.OrderExecution;
import com.irvinsegura.routeplanner.orders.domain.model.ConcurrentOrderChangeException;
import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderNotFoundException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The orders side of a route on the street.
 */
@Service
class OrderExecutionService implements OrderExecution {

    private final OrderRepository orders;
    private final Clock clock;

    OrderExecutionService(OrderRepository orders, Clock clock) {
        this.orders = orders;
        this.clock = clock;
    }

    @Override
    @Transactional
    public List<UUID> markInTransit(Collection<UUID> orderIds) {
        List<UUID> pending = new ArrayList<>();
        for (Order order : orders.findByIds(orderIds)) {
            if (order.status() == OrderStatus.PLANNED) {
                move(order, OrderStatus.IN_TRANSIT, "ROUTE_STARTED");
            } else if (order.status() == OrderStatus.PENDING) {
                pending.add(order.id());
            }
        }
        return pending;
    }

    @Override
    @Transactional
    public void markBackInDepot(Collection<UUID> orderIds) {
        for (Order order : orders.findByIds(orderIds)) {
            if (order.status() == OrderStatus.IN_TRANSIT) {
                move(order, OrderStatus.PLANNED, "STOP_MOVED_TO_UNSTARTED_ROUTE");
            }
        }
    }

    @Override
    @Transactional
    public void markOutcome(UUID orderId, Outcome outcome, String cause) {
        Order order = orders.findById(orderId).orElseThrow(OrderNotFoundException::new);
        OrderStatus target = OrderStatus.valueOf(outcome.name());
        // A cancellation stands: whatever the driver records, the order is not delivered nor rescheduled
        if (order.status() == target || order.status() == OrderStatus.CANCELLED) {
            return;
        }
        if (order.status() == OrderStatus.PLANNED) {
            order = move(order, OrderStatus.IN_TRANSIT, "ROUTE_STARTED");
        }
        move(order, target, cause);
    }

    @Override
    @Transactional
    public void release(Collection<UUID> orderIds, String cause) {
        List<Order> found = orders.findByIds(orderIds);
        for (Order order : found) {
            switch (order.status()) {
                case PLANNED -> move(order, OrderStatus.PENDING, cause);
                case IN_TRANSIT -> move(order, OrderStatus.FAILED, cause);
                default -> {
                    // Already pending, failed, delivered or cancelled: nothing to undo
                }
            }
        }
    }

    private Order move(Order order, OrderStatus target, String cause) {
        Order moved = order.movedTo(target);
        if (!orders.update(moved)) {
            throw new ConcurrentOrderChangeException();
        }
        orders.recordTransition(order.id(), order.status(), target, cause, clock.instant());
        return orders.findById(order.id()).orElseThrow(OrderNotFoundException::new);
    }
}
