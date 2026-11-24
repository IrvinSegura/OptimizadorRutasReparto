package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.customers.LocationRef;
import com.irvinsegura.routeplanner.orders.OrderCancelled;
import com.irvinsegura.routeplanner.orders.OrderRescheduled;
import com.irvinsegura.routeplanner.orders.domain.model.ConcurrentOrderChangeException;
import com.irvinsegura.routeplanner.orders.domain.model.DuplicateOrderRefException;
import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderNotFoundException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderPriority;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.orders.domain.model.UnknownLocationException;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orders of the bound organization: capture, edit, cancel and reschedule.
 */
@Service
public class OrderService {

    private static final int MAX_TEXT_CUSTOMERS = 500;

    private final OrderRepository orders;
    private final CustomerQueries customers;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    OrderService(OrderRepository orders, CustomerQueries customers, Organizations organizations,
            ApplicationEventPublisher events, Clock clock) {
        this.orders = orders;
        this.customers = customers;
        this.organizations = organizations;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public OrderView create(OrderCommand command) {
        OperatingSettings settings = settings();
        checkNotPast(command.serviceDate(), settings);
        if (command.externalRef() != null && !command.externalRef().isBlank()
                && !orders.findByExternalRefs(List.of(command.externalRef().strip())).isEmpty()) {
            throw new DuplicateOrderRefException(command.externalRef().strip());
        }
        LocationRef location = resolve(command);
        Order order = newOrder(Ids.newId(), command.externalRef(), location, command, settings);
        orders.insert(order);
        orders.recordTransition(order.id(), null, OrderStatus.PENDING, "CREATED", clock.instant());
        return view(order);
    }

    @Transactional(readOnly = true)
    public OrderView get(UUID id) {
        return view(own(id));
    }

    /** The order another system sent with this reference, if it did. */
    @Transactional(readOnly = true)
    public Optional<OrderView> findByExternalRef(String externalRef) {
        return Optional.ofNullable(orders.findByExternalRefs(List.of(externalRef)).get(externalRef)).map(this::view);
    }

    @Transactional(readOnly = true)
    public PageResult<OrderView> search(LocalDate date, OrderStatus status, UUID customerId, String text, int page,
            int size) {
        String typed = text == null || text.isBlank() ? null : text.strip();
        // Customers whose name matches; plenty for a search box, which people narrow by typing more
        List<UUID> textCustomers = typed == null ? List.of() : customers.idsMatching(typed, MAX_TEXT_CUSTOMERS);
        PageResult<Order> found = orders.search(new OrderRepository.Filter(date, status, customerId, typed,
                textCustomers), page, size);
        Map<UUID, LocationDetails> locations = customers.locations(
                found.items().stream().map(Order::locationId).distinct().toList());
        return found.map(order -> OrderView.of(order, locations.get(order.locationId())));
    }

    /**
     * New details for a pending order.
     *
     * @param expectedVersion the version the person edited; null skips the check
     */
    @Transactional
    public OrderView update(UUID id, OrderCommand command, Integer expectedVersion) {
        Order current = own(id);
        if (expectedVersion != null && expectedVersion != current.version()) {
            throw new ConcurrentOrderChangeException();
        }
        OperatingSettings settings = settings();
        checkNotPast(command.serviceDate(), settings);
        LocationRef location = resolve(command);
        Order edited = current.edited(location.customerId(), location.locationId(), command.serviceDate(),
                command.kind() == null ? current.kind() : command.kind(),
                command.priority() == null ? current.priority() : command.priority(), Order.quantities(command.demand(), settings.dimensionCount()),
                Order.quantities(command.pickup(), settings.dimensionCount()), command.window(), skills(command),
                command.amountDueCents(), command.notes());
        save(edited);
        return view(own(id));
    }

    @Transactional
    public OrderView cancel(UUID id, String reason) {
        Order current = own(id);
        Order cancelled = current.movedTo(OrderStatus.CANCELLED);
        save(cancelled);
        orders.recordTransition(id, current.status(), OrderStatus.CANCELLED, cause("CANCELLED", reason),
                clock.instant());
        events.publishEvent(new OrderCancelled(TenantContext.requireOrganizationId(), id));
        return view(own(id));
    }

    /**
     * Moves a pending or failed order to another day, as pending.
     */
    @Transactional
    public OrderView reschedule(UUID id, LocalDate date, String reason) {
        checkNotPast(date, settings());
        Order current = own(id);
        Order moved = current.rescheduledTo(date);
        save(moved);
        orders.recordTransition(id, current.status(), OrderStatus.PENDING, cause("RESCHEDULED", reason),
                clock.instant());
        events.publishEvent(new OrderRescheduled(TenantContext.requireOrganizationId(), id, current.serviceDate(),
                date));
        return view(own(id));
    }

    Order newOrder(UUID id, String externalRef, LocationRef location, OrderCommand command,
            OperatingSettings settings) {
        return new Order(id, externalRef, location.customerId(), location.locationId(), command.serviceDate(),
                command.kind() == null ? OrderKind.DELIVERY : command.kind(),
                command.priority() == null ? OrderPriority.NORMAL : command.priority(),
                Order.quantities(command.demand(), settings.dimensionCount()),
                Order.quantities(command.pickup(), settings.dimensionCount()), command.window(), skills(command),
                command.amountDueCents(), settings.currency(), command.notes(), OrderStatus.PENDING, 0,
                clock.instant());
    }

    void checkNotPast(LocalDate date, OperatingSettings settings) {
        if (date == null) {
            throw new InvalidOrderException("The service date is required");
        }
        if (date.isBefore(LocalDate.now(clock.withZone(settings.timeZone())))) {
            throw new InvalidOrderException("The service date %s has already passed".formatted(date));
        }
    }

    OperatingSettings settings() {
        return organizations.operatingSettings(TenantContext.requireOrganizationId());
    }

    private void save(Order order) {
        if (!orders.update(order)) {
            throw new ConcurrentOrderChangeException();
        }
    }

    private LocationRef resolve(OrderCommand command) {
        if (command.locationId() != null) {
            if (command.customerId() == null) {
                throw new InvalidOrderException("Give the customer together with the location");
            }
            return customers.activeLocation(command.customerId(), command.locationId())
                    .orElseThrow(() -> new UnknownLocationException("The customer or location does not exist"));
        }
        if (command.customerCode() != null && !command.customerCode().isBlank()) {
            String code = command.customerCode().strip();
            LocationRef ref = customers.mainLocationsByCode(List.of(code)).get(code);
            if (ref == null) {
                throw new UnknownLocationException("No active customer with the code " + code);
            }
            return ref;
        }
        throw new InvalidOrderException("Give the customer and location, or the customer code");
    }

    private Order own(UUID id) {
        return orders.findById(id).orElseThrow(OrderNotFoundException::new);
    }

    private OrderView view(Order order) {
        return OrderView.of(order, customers.locations(List.of(order.locationId())).get(order.locationId()));
    }

    private static Set<VehicleSkill> skills(OrderCommand command) {
        return command.requiredSkills() == null ? Set.of() : command.requiredSkills();
    }

    private static String cause(String what, String reason) {
        if (reason == null || reason.isBlank()) {
            return what;
        }
        String clean = reason.strip();
        return what + ": " + (clean.length() > 200 ? clean.substring(0, 200) : clean);
    }

    /**
     * @param locationId with {@code customerId}, the location; or leave both null and give {@code customerCode} to use
     *        that customer's main location
     * @param demand per capacity dimension, in base units; null for none
     * @param window hours specific to this order; null uses the location's
     */
    public record OrderCommand(
            String externalRef,
            UUID customerId,
            UUID locationId,
            String customerCode,
            LocalDate serviceDate,
            OrderKind kind,
            OrderPriority priority,
            List<Long> demand,
            List<Long> pickup,
            TimeWindow window,
            Set<VehicleSkill> requiredSkills,
            Long amountDueCents,
            String notes) {
    }
}
