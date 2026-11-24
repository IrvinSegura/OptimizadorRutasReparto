package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.orders.OrderPlanning;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.OrderQueries.OrderedDemand;
import com.irvinsegura.routeplanner.orders.PlannableOrder;
import com.irvinsegura.routeplanner.orders.domain.model.ConcurrentOrderChangeException;
import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderNotFoundException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStateException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The orders side of planning: what a plan is made of, and the state change when it is published or withdrawn.
 */
@Service
class OrderPlanningService implements OrderQueries, OrderPlanning {

    private final OrderRepository orders;
    private final Clock clock;

    OrderPlanningService(OrderRepository orders, Clock clock) {
        this.orders = orders;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PlannableOrder> plannableOn(LocalDate date) {
        return orders.findByDate(date, OrderStatus.plannable()).stream()
                .map(OrderPlanningService::plannable)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlannableOrder> pending(UUID orderId) {
        return orders.findById(orderId)
                .filter(order -> order.status() == OrderStatus.PENDING)
                .map(OrderPlanningService::plannable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderedDemand> demandBetween(LocalDate from, LocalDate to) {
        return orders.demandBetween(from, to).stream()
                .map(past -> new OrderedDemand(past.customerId(), past.locationId(), past.serviceDate(),
                        past.demand()))
                .toList();
    }

    private static PlannableOrder plannable(Order order) {
        return new PlannableOrder(order.id(), order.externalRef(), order.customerId(), order.locationId(),
                order.serviceDate(), order.kind().name(), order.priority().name(), order.demand(), order.pickup(),
                order.window(), order.requiredSkills(), order.amountDueCents(), order.notes(),
                order.status() == OrderStatus.PLANNED);
    }

    @Override
    @Transactional
    public void markPlanned(LocalDate serviceDate, Collection<UUID> orderIds) {
        List<Order> found = load(orderIds);
        for (Order order : found) {
            if (!order.serviceDate().equals(serviceDate)) {
                throw new OrderStateException("Order %s was moved to %s; create a new scenario for %s"
                        .formatted(order.externalRef(), order.serviceDate(), serviceDate));
            }
            // A scenario made earlier may still hold an order that went out on a route, or was cancelled, since
            if (order.status() != OrderStatus.PENDING && order.status() != OrderStatus.PLANNED) {
                throw new OrderStateException("Order %s is %s now; update the scenario before publishing it"
                        .formatted(order.externalRef(), order.status()));
            }
        }
        for (Order order : found) {
            if (order.status() != OrderStatus.PLANNED) {
                move(order, OrderStatus.PLANNED, "PLAN_PUBLISHED");
            }
        }
    }

    @Override
    @Transactional
    public void markUnplanned(Collection<UUID> orderIds) {
        for (Order order : load(orderIds)) {
            if (order.status() == OrderStatus.PLANNED) {
                move(order, OrderStatus.PENDING, "PLAN_WITHDRAWN");
            }
        }
    }

    private List<Order> load(Collection<UUID> orderIds) {
        List<Order> found = orders.findByIds(orderIds);
        if (found.size() != orderIds.stream().distinct().count()) {
            throw new OrderNotFoundException();
        }
        return found;
    }

    private void move(Order order, OrderStatus target, String cause) {
        if (!orders.update(order.movedTo(target))) {
            throw new ConcurrentOrderChangeException();
        }
        orders.recordTransition(order.id(), order.status(), target, cause, clock.instant());
    }
}
