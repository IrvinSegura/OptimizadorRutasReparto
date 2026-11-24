package com.irvinsegura.routeplanner.orders.domain.port;

import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The bound organization's orders.
 */
public interface OrderRepository {

    void insert(Order order);

    /**
     * Saves the order if nobody changed it since it was read at {@code order.version()}, and raises its version.
     *
     * @return false if someone else changed it first: nothing was saved
     */
    boolean update(Order order);

    Optional<Order> findById(UUID id);

    List<Order> findByIds(Collection<UUID> ids);

    Map<String, Order> findByExternalRefs(Collection<String> refs);

    /**
     * Orders on a date in any of the statuses, oldest first.
     */
    List<Order> findByDate(LocalDate date, Set<OrderStatus> statuses);

    /**
     * What each order between the dates (both included) asked for, by day: every state but cancelled, and no
     * pickups, which ask for nothing.
     */
    List<PastDemand> demandBetween(LocalDate from, LocalDate to);

    PageResult<Order> search(Filter filter, int page, int size);

    /**
     * @param demand per capacity dimension of the organization, in base units
     */
    record PastDemand(UUID customerId, UUID locationId, LocalDate serviceDate, List<Long> demand) {
    }

    void recordTransition(UUID orderId, OrderStatus from, OrderStatus to, String cause, Instant at);

    /**
     * @param date null for any date
     * @param status null for any status
     * @param customerId null for any customer
     */
    /**
     * @param text null for any; otherwise the order reference contains it, or the order is of one of textCustomers
     * @param textCustomers the customers whose name or code matches the text
     */
    record Filter(LocalDate date, OrderStatus status, UUID customerId, String text,
            java.util.Collection<UUID> textCustomers) {

        public Filter(LocalDate date, OrderStatus status, UUID customerId) {
            this(date, status, customerId, null, java.util.List.of());
        }
    }
}
