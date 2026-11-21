package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.DispatchStateException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.orders.OrderCancelled;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Takes a cancelled order's stop off its route, so the driver neither carries it nor gets stuck delivering it. Runs in
 * the cancellation's transaction: the order and its stop change together or not at all. An order that shares its stop
 * with others is refused, since the stop's amount to collect and load add up every order on it; the driver records it
 * as rejected at delivery instead.
 */
@Component
class OrderCancellationListener {

    private static final String CANCELLED_REASON = "Pedido cancelado";

    private final DispatchRepository dispatch;
    private final ApplicationEventPublisher events;

    OrderCancellationListener(DispatchRepository dispatch, ApplicationEventPublisher events) {
        this.dispatch = dispatch;
        this.events = events;
    }

    @EventListener
    void on(OrderCancelled event) {
        dispatch.stopOfOrder(event.orderId())
                .filter(found -> found.status().isOpen())
                .ifPresent(found -> takeOff(event, found));
    }

    private void takeOff(OrderCancelled event, Stop found) {
        // Route before stop, the order every other change on a route locks them in
        Route route = dispatch.findRouteForUpdate(found.routeId()).orElseThrow(RouteNotFoundException::new);
        Stop stop = dispatch.findStopForUpdate(found.id()).orElseThrow(StopNotFoundException::new);
        if (!stop.status().isOpen() || !stop.orderIds().contains(event.orderId())) {
            return;
        }
        if (stop.orderIds().size() > 1) {
            throw new DispatchStateException("ORDER_SHARES_STOP", ("The order shares its stop with %d others; cancel "
                    + "the stop, or have the driver record it as rejected").formatted(stop.orderIds().size() - 1));
        }
        Stop cancelled = stop.cancelled(CANCELLED_REASON);
        if (!dispatch.updateStop(cancelled)) {
            throw new DispatchStateException("STOP_CHANGED", "The stop changed meanwhile; reload and try again");
        }
        dispatch.touchRoute(route.id());
        events.publishEvent(new DispatchEvent.StopCancelled(event.organizationId(), route.id(), route.serviceDate(),
                stop.id(), stop.customerName(), cancelled.orderIds()));
    }
}
