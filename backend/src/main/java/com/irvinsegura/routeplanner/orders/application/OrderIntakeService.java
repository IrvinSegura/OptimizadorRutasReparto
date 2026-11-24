package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.orders.OrderIntake;
import com.irvinsegura.routeplanner.orders.application.OrderService.OrderCommand;
import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStateException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orders captured by other modules under their own reference: the same reference always answers the same order.
 */
@Service
class OrderIntakeService implements OrderIntake {

    private final OrderService orders;

    OrderIntakeService(OrderService orders) {
        this.orders = orders;
    }

    @Override
    @Transactional
    public CapturedOrder capture(OrderCapture capture) {
        if (capture.externalRef() == null || capture.externalRef().isBlank()) {
            throw new InvalidOrderException("A captured order needs its reference");
        }
        OrderCommand command = new OrderCommand(capture.externalRef(), capture.customerId(), capture.locationId(),
                null, capture.serviceDate(), OrderKind.DELIVERY, null, capture.demand(), null, null, null,
                capture.amountDueCents(), capture.notes());
        Optional<OrderView> existing = orders.findByExternalRef(capture.externalRef().strip());
        if (existing.isEmpty()) {
            OrderView created = orders.create(command);
            return new CapturedOrder(created.id(), created.externalRef(), created.serviceDate(), true);
        }
        OrderView current = existing.get();
        if (current.status() != OrderStatus.PENDING) {
            throw new OrderStateException("The order %s is %s and no longer changes"
                    .formatted(current.externalRef(), current.status()));
        }
        OrderView changed = orders.update(current.id(), command, current.version());
        return new CapturedOrder(changed.id(), changed.externalRef(), changed.serviceDate(), false);
    }

    @Override
    @Transactional
    public boolean withdraw(String externalRef, String reason) {
        if (externalRef == null || externalRef.isBlank()) {
            return false;
        }
        Optional<OrderView> existing = orders.findByExternalRef(externalRef.strip())
                .filter(order -> order.status() == OrderStatus.PENDING);
        existing.ifPresent(order -> orders.cancel(order.id(), reason));
        return existing.isPresent();
    }
}
