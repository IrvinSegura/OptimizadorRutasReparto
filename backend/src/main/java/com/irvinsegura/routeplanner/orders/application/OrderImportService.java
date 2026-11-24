package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationRef;
import com.irvinsegura.routeplanner.orders.application.OrderService.OrderCommand;
import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.orders.domain.model.Order;
import com.irvinsegura.routeplanner.orders.domain.model.OrderKind;
import com.irvinsegura.routeplanner.orders.domain.model.OrderPriority;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStatus;
import com.irvinsegura.routeplanner.orders.domain.port.OrderRepository;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport.RowError;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles.Table;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles.TableRow;
import com.irvinsegura.routeplanner.shared.domain.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Imports the day's orders from a spreadsheet, one row per order to a customer's main location. A reference that
 * already exists updates that order while it is still pending, so a corrected file can be imported again. All or
 * nothing.
 *
 * <p>Columns (Spanish or English): {@code referencia/folio}, {@code cliente/codigo_cliente} (the customer code),
 * {@code fecha} (2026-11-12 or 12/11/2026; the default date otherwise), {@code tipo} (ENTREGA, RECOLECCION,
 * ENTREGA_Y_RETORNO; inferred from the quantities when blank), {@code prioridad} (NORMAL, ALTA, OBLIGATORIA),
 * quantities per capacity dimension ({@code peso_kg}, {@code volumen_m3}, {@code cajas}, {@code tarimas},
 * {@code piezas}) and the same with {@code recoleccion_} for what is collected, {@code ventana} ("08:00-11:00"),
 * {@code cobro} (amount to collect), {@code requisitos} and {@code notas}.
 */
@Service
public class OrderImportService {

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/uuuu"), DateTimeFormatter.ofPattern("uuuu/M/d"),
            DateTimeFormatter.ofPattern("d-M-uuuu"));

    private final OrderRepository orders;
    private final OrderService orderService;
    private final CustomerQueries customers;
    private final Clock clock;

    OrderImportService(OrderRepository orders, OrderService orderService, CustomerQueries customers, Clock clock) {
        this.orders = orders;
        this.orderService = orderService;
        this.customers = customers;
        this.clock = clock;
    }

    /**
     * @param defaultDate the service date of rows without one; null requires a date on every row
     * @param skipInvalid save the rows without errors even if others have them; otherwise any error saves nothing
     */
    @Transactional
    public ImportReport importFile(String fileName, byte[] content, LocalDate defaultDate, boolean dryRun,
            boolean skipInvalid) {
        Table table = TabularFiles.read(fileName, content);
        OperatingSettings settings = orderService.settings();
        List<RowError> errors = new ArrayList<>();
        if (table.rows().isEmpty()) {
            errors.add(new RowError(0, null, "The file has no rows"));
        }
        Set<String> codes = new HashSet<>();
        Set<String> refs = new HashSet<>();
        table.rows().forEach(row -> {
            String code = customerCode(row);
            if (code != null) {
                codes.add(code);
            }
            String ref = externalRef(row);
            if (ref != null) {
                refs.add(ref);
            }
        });
        Map<String, LocationRef> locations = customers.mainLocationsByCode(codes);
        Map<String, Order> existing = orders.findByExternalRefs(refs);
        List<Order> toInsert = new ArrayList<>();
        List<Order> toUpdate = new ArrayList<>();
        Map<String, Integer> firstLines = new HashMap<>();
        Set<String> repeated = new HashSet<>();
        for (TableRow row : table.rows()) {
            Order parsed = parse(row, settings, defaultDate, locations, errors);
            if (parsed == null) {
                continue;
            }
            if (parsed.externalRef() != null && firstLines.putIfAbsent(parsed.externalRef(), row.line()) != null) {
                errors.add(new RowError(row.line(), "referencia",
                        "The reference %s appears twice in the file".formatted(parsed.externalRef())));
                repeated.add(parsed.externalRef());
                continue;
            }
            Order current = parsed.externalRef() == null ? null : existing.get(parsed.externalRef());
            if (current == null) {
                toInsert.add(parsed);
            } else if (current.status() != OrderStatus.PENDING) {
                errors.add(new RowError(row.line(), "referencia", "The order %s is already %s and cannot change"
                        .formatted(current.externalRef(), current.status())));
            } else {
                toUpdate.add(field(row, errors, "referencia", () -> current.edited(parsed.customerId(),
                        parsed.locationId(), parsed.serviceDate(), parsed.kind(), parsed.priority(), parsed.demand(),
                        parsed.pickup(), parsed.window(), parsed.requiredSkills(), parsed.amountDueCents(),
                        parsed.notes())));
            }
        }
        // Which of the repeated rows is right is not for the import to guess: none of them is saved
        for (String ref : repeated) {
            errors.add(new RowError(firstLines.get(ref), "referencia",
                    "The reference %s appears twice in the file".formatted(ref)));
        }
        errors.sort(Comparator.comparingInt(RowError::line));
        toInsert.removeIf(order -> repeated.contains(order.externalRef()));
        toUpdate.removeIf(order -> order == null || repeated.contains(order.externalRef()));
        boolean nothingToSave = toInsert.isEmpty() && toUpdate.isEmpty();
        if (dryRun || nothingToSave || (!errors.isEmpty() && !skipInvalid)) {
            return ImportReport.of(dryRun, false, table.rows().size(), toInsert.size(), toUpdate.size(), errors);
        }
        for (Order order : toInsert) {
            orders.insert(order);
            orders.recordTransition(order.id(), null, OrderStatus.PENDING, "IMPORTED", clock.instant());
        }
        for (Order order : toUpdate) {
            if (!orders.update(order)) {
                throw new com.irvinsegura.routeplanner.orders.domain.model.ConcurrentOrderChangeException();
            }
        }
        return ImportReport.of(false, true, table.rows().size(), toInsert.size(), toUpdate.size(), errors);
    }

    private Order parse(TableRow row, OperatingSettings settings, LocalDate defaultDate,
            Map<String, LocationRef> locations, List<RowError> errors) {
        int before = errors.size();
        String code = customerCode(row);
        LocationRef location = null;
        if (code == null) {
            errors.add(new RowError(row.line(), "cliente", "The customer code is missing"));
        } else {
            location = locations.get(code);
            if (location == null) {
                errors.add(new RowError(row.line(), "cliente", "No active customer with the code " + code));
            }
        }
        LocalDate date = field(row, errors, "fecha", () -> date(row, defaultDate));
        if (date != null) {
            field(row, errors, "fecha", () -> {
                orderService.checkNotPast(date, settings);
                return date;
            });
        }
        List<Long> demand = field(row, errors, "cantidades", () -> DemandColumns.read(row, settings, ""));
        List<Long> pickup = field(row, errors, "recoleccion", () -> DemandColumns.read(row, settings, "recoleccion_"));
        OrderPriority priority = field(row, errors, "prioridad",
                () -> OrderPriority.parse(row.get("prioridad", "priority")));
        TimeWindow window = field(row, errors, "ventana", () -> {
            List<TimeWindow> windows = TimeWindow.parseList(row.get("ventana", "window", "horario"));
            if (windows.size() > 1) {
                throw new InvalidOrderException("An order has one window; leave it blank to use the customer's");
            }
            return windows.isEmpty() ? null : windows.getFirst();
        });
        Set<VehicleSkill> skills = field(row, errors, "requisitos",
                () -> VehicleSkill.parseList(row.get("requisitos", "skills", "required_skills")));
        Long amount = field(row, errors, "cobro", () -> cents(row.get("cobro", "monto", "importe", "amount")));
        if (errors.size() > before) {
            return null;
        }
        OrderKind kind = field(row, errors, "tipo", () -> kind(row.get("tipo", "kind", "type"), demand, pickup));
        if (errors.size() > before) {
            return null;
        }
        LocationRef target = location;
        return field(row, errors, "cantidades", () -> orderService.newOrder(Ids.newId(), externalRef(row), target,
                new OrderCommand(externalRef(row), null, null, null, date, kind, priority, demand, pickup, window,
                        skills, amount, row.get("notas", "notes", "indicaciones")), settings));
    }

    private static String customerCode(TableRow row) {
        return row.get("cliente", "codigo_cliente", "codigo", "customer", "customer_code");
    }

    private static String externalRef(TableRow row) {
        return row.get("referencia", "folio", "pedido", "ref", "reference", "order");
    }

    private static LocalDate date(TableRow row, LocalDate defaultDate) {
        String text = row.get("fecha", "fecha_entrega", "date", "service_date");
        if (text == null) {
            if (defaultDate == null) {
                throw new InvalidOrderException("The date is missing; add it or choose a date for the whole file");
            }
            return defaultDate;
        }
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException e) {
                // Try the next format
            }
        }
        throw new InvalidOrderException("Write dates as 2026-11-12 or 12/11/2026, not " + text);
    }

    // Blank means a delivery, unless the row only collects (a pickup) or does both (a delivery with returns)
    private static OrderKind kind(String text, List<Long> demand, List<Long> pickup) {
        if (text != null && !text.isBlank()) {
            return OrderKind.parse(text);
        }
        boolean collects = pickup.stream().anyMatch(value -> value > 0);
        boolean delivers = demand.stream().anyMatch(value -> value > 0);
        if (!collects) {
            return OrderKind.DELIVERY;
        }
        return delivers ? OrderKind.DELIVERY_AND_RETURN : OrderKind.PICKUP;
    }

    /**
     * {@code $1,250.50}, {@code 1250.5} and {@code 1250,50} are all 125050 cents.
     */
    static Long cents(String text) {
        if (text == null) {
            return null;
        }
        String clean = text.replace("$", "").replace(" ", "");
        int lastComma = clean.lastIndexOf(',');
        if (clean.contains(".")) {
            clean = clean.replace(",", "");
        } else if (lastComma >= 0 && clean.length() - lastComma - 1 <= 2) {
            clean = clean.replace(',', '.');
        } else {
            clean = clean.replace(",", "");
        }
        try {
            BigDecimal amount = new BigDecimal(clean);
            if (!Decimals.bounded(amount)) {
                throw new ArithmeticException("out of range");
            }
            return amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new InvalidOrderException("The amount must be a number such as 1250.50, not " + text);
        }
    }

    // Runs one parsing step and turns a business rule violation into a row error for that column
    private static <T> T field(TableRow row, List<RowError> errors, String column, Supplier<T> step) {
        try {
            return step.get();
        } catch (DomainException e) {
            errors.add(new RowError(row.line(), column, e.getMessage()));
            return null;
        }
    }
}
