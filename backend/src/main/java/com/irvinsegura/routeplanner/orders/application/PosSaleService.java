package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.orders.application.OrderService.OrderCommand;
import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderNotFoundException;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.shared.domain.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * The point-of-sale connector: a sale to deliver becomes an order, once. The POS sends the sale as it has it (its
 * folio, the customer's code, the items with their unit weight and volume) and may send it again when it is unsure
 * the first try arrived; the same folio always answers the same order. How the delivery went goes back to the POS by
 * the {@code order.delivered} and {@code order.failed} webhooks, which carry the order's reference.
 */
@Service
public class PosSaleService {

    /** Orders from the POS are referenced as {@code POS-<folio>}, so they never clash with ones typed by hand. */
    public static final String REF_PREFIX = "POS-";
    private static final int MAX_NOTES = 500;
    private static final int LISTED_ITEMS = 5;

    private final OrderService orders;

    PosSaleService(OrderService orders) {
        this.orders = orders;
    }

    /**
     * @return the order and whether this call created it (false: the folio had already arrived)
     */
    public Received receive(PosSale sale) {
        String ref = ref(sale.folio());
        return orders.findByExternalRef(ref)
                .map(existing -> new Received(existing, false))
                .orElseGet(() -> new Received(orders.create(command(ref, sale, orders.settings())), true));
    }

    /** The POS cancelled the sale: its order is cancelled too, unless it already left with a driver. */
    public OrderView cancel(String folio, String reason) {
        OrderView order = orders.findByExternalRef(ref(folio)).orElseThrow(OrderNotFoundException::new);
        if (order.status() == OrderStatus.CANCELLED) {
            return order;
        }
        return orders.cancel(order.id(), reason == null || reason.isBlank() ? "Cancelada en el punto de venta" : reason);
    }

    static String ref(String folio) {
        if (folio == null || folio.isBlank()) {
            throw new InvalidOrderException("The sale needs its folio");
        }
        String ref = REF_PREFIX + folio.strip();
        if (ref.length() > 60) {
            throw new InvalidOrderException("The folio is too long");
        }
        return ref;
    }

    static OrderCommand command(String ref, PosSale sale, OperatingSettings settings) {
        List<PosItem> items = sale.items() == null ? List.of() : sale.items();
        if (items.isEmpty()) {
            throw new InvalidOrderException("The sale has no items to deliver");
        }
        Long amountDue = sale.collectOnDelivery() ? cents(sale.total()) : null;
        return new OrderCommand(ref, null, null, sale.customerCode(), sale.deliveryDate(), OrderKind.DELIVERY, null,
                demand(items, settings), null, null, null, amountDue, notes(sale, items));
    }

    /** Each of the organization's dimensions, in base units: grams, cubic centimeters, pieces. */
    static List<Long> demand(List<PosItem> items, OperatingSettings settings) {
        List<Long> demand = new ArrayList<>();
        for (String dimension : settings.capacityDimensions()) {
            demand.add(switch (dimension) {
                case "WEIGHT" -> sum(items, item -> base(item.quantity(), item.unitWeightKg(), 1_000));
                case "VOLUME" -> sum(items, item -> base(item.quantity(), item.unitVolumeM3(), 1_000_000));
                case "BOXES" -> sum(items, item -> item.boxes() == null ? 0 : item.boxes());
                case "UNITS" -> sum(items, item -> base(item.quantity(), BigDecimal.ONE, 1));
                default -> 0L;
            });
        }
        return demand;
    }

    private static long sum(List<PosItem> items, ToLongFunction<PosItem> amount) {
        return items.stream().mapToLong(amount).sum();
    }

    private static long base(BigDecimal quantity, BigDecimal perUnit, long factor) {
        if (quantity == null || perUnit == null) {
            return 0;
        }
        if (quantity.signum() < 0 || perUnit.signum() < 0) {
            throw new InvalidOrderException("Quantities cannot be negative");
        }
        if (!Decimals.bounded(quantity) || !Decimals.bounded(perUnit)) {
            throw new InvalidOrderException("A quantity is out of range");
        }
        return quantity.multiply(perUnit).multiply(BigDecimal.valueOf(factor))
                .setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static Long cents(BigDecimal total) {
        if (total == null || total.signum() < 0) {
            throw new InvalidOrderException("A sale collected on delivery needs its total");
        }
        if (!Decimals.bounded(total)) {
            throw new InvalidOrderException("The total is out of range");
        }
        return total.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** "Venta POS A-1042: 12 Refresco 600 ml, 3 Agua 1 l y 4 más. <the POS's notes>", cut to what fits. */
    static String notes(PosSale sale, List<PosItem> items) {
        String listed = items.stream().limit(LISTED_ITEMS)
                .map(item -> quantity(item.quantity()) + " " + Objects.requireNonNullElse(item.description(), item.sku()))
                .collect(Collectors.joining(", "));
        String more = items.size() > LISTED_ITEMS ? " y %d más".formatted(items.size() - LISTED_ITEMS) : "";
        String text = "Venta POS %s: %s%s.".formatted(sale.folio().strip(), listed, more);
        if (sale.notes() != null && !sale.notes().isBlank()) {
            text += " " + sale.notes().strip();
        }
        return text.length() > MAX_NOTES ? text.substring(0, MAX_NOTES - 1) + "…" : text;
    }

    private static String quantity(BigDecimal quantity) {
        return quantity == null || !Decimals.bounded(quantity) ? "?" : quantity.stripTrailingZeros().toPlainString().toLowerCase(Locale.ROOT);
    }

    /**
     * A sale with delivery as the POS has it.
     *
     * @param folio the POS's own sale number, unique within the organization
     * @param collectOnDelivery the driver collects {@code total} (a cash sale); false for a sale on credit
     */
    public record PosSale(String folio, String customerCode, LocalDate deliveryDate, List<PosItem> items,
            BigDecimal total, boolean collectOnDelivery, String notes) {
    }

    /**
     * @param unitWeightKg and {@code unitVolumeM3} per piece; missing ones count as nothing
     * @param boxes how many boxes the line travels in, when the POS knows
     */
    public record PosItem(String sku, String description, BigDecimal quantity, BigDecimal unitWeightKg,
            BigDecimal unitVolumeM3, Integer boxes) {
    }

    public record Received(OrderView order, boolean created) {
    }
}
