package com.irvinsegura.routeplanner.sales.application;

import com.irvinsegura.routeplanner.analytics.DemandForecasts;
import com.irvinsegura.routeplanner.analytics.DemandForecasts.ExpectedOrder;
import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.notifications.StoreNotices;
import com.irvinsegura.routeplanner.notifications.StoreOrders;
import com.irvinsegura.routeplanner.orders.OrderIntake;
import com.irvinsegura.routeplanner.orders.OrderIntake.CapturedOrder;
import com.irvinsegura.routeplanner.orders.OrderIntake.OrderCapture;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.OrderQueries.OrderedDemand;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderOffer;
import com.irvinsegura.routeplanner.sales.domain.model.AutoOrderSettings;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.InvalidSalesRequestException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesConflictException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesNotFoundException;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.SalesVisit;
import com.irvinsegura.routeplanner.sales.domain.port.AutoOrderRepository;
import com.irvinsegura.routeplanner.sales.domain.port.SalesRouteRepository;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Auto-orders: the day before a store usually orders, the forecast's order goes to the store, which confirms it
 * (with the same or other quantities), or says "not this time", from its own page. Small and regular stores no longer
 * need a rep's visit for that; the reps keep the stores they visit that day. A confirmed offer is an order for the
 * delivery day with a short reference like AP-261116-004, from the same daily counter as the reps' orders. The
 * organization must be bound.
 */
@Service
public class AutoOrderService implements StoreOrders {

    /** Each quantity, in base units: far above any real order, low enough to never overflow a sum. */
    static final long MAX_QUANTITY = 1_000_000_000L;
    /** A store may order more than suggested, but not without bound: a forwarded link must not order a truckload. */
    static final long MAX_TIMES_SUGGESTED = 5;
    private static final String REF_PREFIX = "AP-";
    private static final DateTimeFormatter REF_DAY = DateTimeFormatter.ofPattern("yyMMdd");
    private static final String ORDER_NOTE = "Autopedido confirmado por la tienda";

    private final AutoOrderRepository offers;
    private final SalesRouteRepository routes;
    private final DemandForecasts forecasts;
    private final OrderQueries orderQueries;
    private final OrderIntake orders;
    private final CustomerQueries customers;
    private final Organizations organizations;
    private final StoreNotices notices;
    private final TransactionTemplate transactions;
    private final Clock clock;

    AutoOrderService(AutoOrderRepository offers, SalesRouteRepository routes, DemandForecasts forecasts,
            OrderQueries orderQueries, OrderIntake orders, CustomerQueries customers, Organizations organizations,
            StoreNotices notices, PlatformTransactionManager transactionManager, Clock clock) {
        this.offers = offers;
        this.routes = routes;
        this.forecasts = forecasts;
        this.orderQueries = orderQueries;
        this.orders = orders;
        this.customers = customers;
        this.organizations = organizations;
        this.notices = notices;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public AutoOrderSettings settings() {
        return transactions.execute(status -> offers.settings().orElseGet(AutoOrderSettings::defaults));
    }

    public AutoOrderSettings saveSettings(AutoOrderSettings settings) {
        transactions.executeWithoutResult(status -> offers.saveSettings(settings, clock.instant()));
        return settings;
    }

    /**
     * The automatic round: once the time to send has come, the stores expected on the next delivery day get their
     * offer, once per day however many times this runs or on how many instances.
     *
     * @return how many offers went out
     */
    public int sendDue() {
        AutoOrderSettings settings = settings();
        if (!settings.enabled()) {
            return 0;
        }
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone()));
        LocalTime time = now.toLocalTime();
        if (time.isBefore(settings.sendAt()) || !time.isBefore(settings.respondBy())) {
            return 0;
        }
        LocalDate today = now.toLocalDate();
        LocalDate delivery = PresalesService.deliveryDayAfter(today);
        return transactions.execute(status -> offers.startRound(delivery, now.toInstant())
                ? offer(settings, today, delivery) : 0);
    }

    /**
     * Sends the next delivery day's offers now, whether or not the automatic round is on or has run. Stores that
     * already have one are left alone.
     *
     * @return how many offers went out
     */
    public int sendNow() {
        AutoOrderSettings settings = settings();
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone()));
        if (!now.toLocalTime().isBefore(settings.respondBy())) {
            throw new SalesConflictException("AUTO_ORDER_CLOSED",
                    "Today's time to answer is over; the next offers go out tomorrow");
        }
        LocalDate today = now.toLocalDate();
        return transactions.execute(status -> offer(settings, today, PresalesService.deliveryDayAfter(today)));
    }

    /**
     * The offers of a delivery day for the panel.
     *
     * @param date null for the next delivery day
     */
    public DayView day(LocalDate date) {
        return transactions.execute(status -> {
            OperatingSettings operating = operating();
            AutoOrderSettings settings = offers.settings().orElseGet(AutoOrderSettings::defaults);
            LocalDate today = LocalDate.now(clock.withZone(operating.timeZone()));
            LocalDate delivery = date == null ? PresalesService.deliveryDayAfter(today) : date;
            List<AutoOrderOffer> found = offers.day(delivery);
            Map<UUID, LocationDetails> places = found.isEmpty() ? Map.of()
                    : customers.locations(found.stream().map(AutoOrderOffer::locationId).toList());
            Instant now = clock.instant();
            List<OfferView> views = found.stream()
                    .map(offer -> OfferView.of(offer, places.get(offer.locationId()), now))
                    .sorted(Comparator.comparing(OfferView::customerName, Comparator.nullsLast(String::compareTo)))
                    .toList();
            return new DayView(delivery, operating.timeZone().getId(), settings, operating.capacityDimensions(),
                    operating.capacityUnits(), views, count(views, "CONFIRMED"), count(views, "DECLINED"),
                    count(views, "OFFERED"), count(views, "EXPIRED"));
        });
    }

    @Override
    public java.util.Optional<StoreOffer> currentOffer(UUID locationId) {
        return transactions.execute(status -> offers.latestFrom(locationId, today()).map(this::storeOffer));
    }

    @Override
    public StoreOffer confirm(UUID locationId, UUID offerId, List<Long> quantities) {
        return transactions.execute(status -> {
            AutoOrderOffer offer = openOffer(locationId, offerId);
            List<Long> ordered = quantities(quantities, offer.suggested());
            // A confirmed offer changes its own order; after "not this time" that order is cancelled, so a new one
            String ref = offer.status() == AutoOrderOffer.Status.CONFIRMED ? offer.orderRef()
                    : REF_PREFIX + offer.deliveryDate().format(REF_DAY)
                            + "-%03d".formatted(routes.nextOrderNumber(offer.deliveryDate()));
            CapturedOrder order = orders.capture(new OrderCapture(ref, offer.customerId(), offer.locationId(),
                    offer.deliveryDate(), ordered, null, ORDER_NOTE));
            offers.answer(offer.id(), AutoOrderOffer.Status.CONFIRMED, ordered, order.orderId(),
                    order.externalRef(), clock.instant());
            return storeOffer(offers.lock(offer.id()).orElseThrow());
        });
    }

    @Override
    public StoreOffer decline(UUID locationId, UUID offerId) {
        return transactions.execute(status -> {
            AutoOrderOffer offer = openOffer(locationId, offerId);
            if (offer.status() == AutoOrderOffer.Status.CONFIRMED
                    && !orders.withdraw(offer.orderRef(), "La tienda respondió «esta vez no» a su pedido sugerido")) {
                throw new SalesConflictException("AUTO_ORDER_IN_PREPARATION",
                        "The order is already being prepared; the store has to call the office to change it");
            }
            offers.answer(offer.id(), AutoOrderOffer.Status.DECLINED, null, null, null, clock.instant());
            return storeOffer(offers.lock(offer.id()).orElseThrow());
        });
    }

    // Joins the caller's transaction
    private int offer(AutoOrderSettings settings, LocalDate today, LocalDate delivery) {
        ZoneId zone = zone();
        Instant now = clock.instant();
        Instant respondBy = today.atTime(settings.respondBy()).atZone(zone).toInstant();
        Map<UUID, ExpectedOrder> expected = forecasts.expectedAll(delivery);
        Set<UUID> leftOut = new HashSet<>();
        // A store that already ordered needs no reminder; one a rep visits today orders through the rep
        orderQueries.demandBetween(delivery, delivery).stream().map(OrderedDemand::locationId).forEach(leftOut::add);
        routes.day(today).stream().map(SalesRoute::visits).flatMap(List::stream).map(SalesVisit::locationId)
                .forEach(leftOut::add);
        List<ExpectedOrder> candidates = expected.values().stream()
                .filter(order -> settings.accepts(order.confidence()))
                .filter(order -> !leftOut.contains(order.locationId()))
                .filter(order -> order.quantities().stream().anyMatch(quantity -> quantity > 0))
                .toList();
        if (candidates.isEmpty()) {
            return 0;
        }
        Map<UUID, LocationDetails> places = customers.activeLocations(
                candidates.stream().map(ExpectedOrder::locationId).toList());
        int sent = 0;
        for (ExpectedOrder order : candidates) {
            LocationDetails place = places.get(order.locationId());
            // Without a phone or an email the store would never hear about it
            if (place == null || (blank(place.phone()) && blank(place.email()))) {
                continue;
            }
            AutoOrderOffer offer = AutoOrderOffer.offer(Ids.newId(), place.locationId(), place.customerId(),
                    delivery, order.quantities(), order.confidence(), respondBy, now);
            // Queued in this same transaction: a store hears about an offer only if it is saved
            if (offers.insertIfAbsent(offer)) {
                notices.queueSuggestedOrder(offer.id(), offer.locationId(), offer.suggested(), respondBy);
                sent++;
            }
        }
        return sent;
    }

    private AutoOrderOffer openOffer(UUID locationId, UUID offerId) {
        AutoOrderOffer offer = offers.lock(offerId)
                .filter(found -> found.locationId().equals(locationId))
                .orElseThrow(() -> new SalesNotFoundException("AUTO_ORDER_NOT_FOUND", "Suggested order not found"));
        if (!offer.open(clock.instant())) {
            throw new SalesConflictException("AUTO_ORDER_CLOSED",
                    "The time to answer this suggested order is over; call the office to change it");
        }
        return offer;
    }

    private List<Long> quantities(List<Long> quantities, List<Long> suggested) {
        int dimensions = operating().dimensionCount();
        if (quantities == null || quantities.size() != dimensions) {
            throw new InvalidSalesRequestException("INVALID_AUTO_ORDER",
                    "An order has one quantity per capacity dimension (%d)".formatted(dimensions));
        }
        if (quantities.stream().anyMatch(quantity -> quantity == null || quantity < 0 || quantity > MAX_QUANTITY)
                || quantities.stream().allMatch(quantity -> quantity == 0)) {
            throw new InvalidSalesRequestException("INVALID_AUTO_ORDER",
                    "An order needs quantities of zero or more, and at least one above zero");
        }
        for (int i = 0; i < quantities.size(); i++) {
            long usual = suggested != null && i < suggested.size() && suggested.get(i) != null ? suggested.get(i) : 0;
            if (usual > 0 && quantities.get(i) > usual * MAX_TIMES_SUGGESTED) {
                throw new InvalidSalesRequestException("AUTO_ORDER_TOO_LARGE",
                        "An order can be at most %d times the suggested one; call the office for more"
                                .formatted(MAX_TIMES_SUGGESTED));
            }
        }
        return List.copyOf(quantities);
    }

    private StoreOffer storeOffer(AutoOrderOffer offer) {
        Instant now = clock.instant();
        return new StoreOffer(offer.id(), offer.deliveryDate(), offer.suggested(), offer.ordered(),
                offer.statusAt(now), offer.orderRef(), offer.respondBy(), offer.open(now));
    }

    private static int count(List<OfferView> views, String status) {
        return (int) views.stream().filter(view -> view.status().equals(status)).count();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(zone()));
    }

    private ZoneId zone() {
        return operating().timeZone();
    }

    private OperatingSettings operating() {
        return organizations.operatingSettings(TenantContext.requireOrganizationId());
    }

    /**
     * @param dimensions the organization's capacity dimensions, in the order of each offer's quantities;
     *        {@code units}, their base units
     */
    public record DayView(LocalDate deliveryDate, String timeZone, AutoOrderSettings settings,
            List<String> dimensions, List<String> units, List<OfferView> offers, int confirmed, int declined,
            int waiting, int expired) {
    }

    /**
     * @param status OFFERED (waiting for the store), CONFIRMED, DECLINED or EXPIRED
     */
    public record OfferView(UUID id, UUID locationId, UUID customerId, String customerCode, String customerName,
            String label, List<Long> suggested, List<Long> ordered, String confidence, String status,
            UUID orderId, String orderRef, Instant respondBy, Instant createdAt, Instant answeredAt) {

        static OfferView of(AutoOrderOffer offer, LocationDetails place, Instant now) {
            return new OfferView(offer.id(), offer.locationId(), offer.customerId(),
                    place == null ? null : place.customerCode(), place == null ? null : place.customerName(),
                    place == null ? null : place.label(), offer.suggested(), offer.ordered(), offer.confidence(),
                    offer.statusAt(now), offer.orderId(), offer.orderRef(), offer.respondBy(), offer.createdAt(),
                    offer.answeredAt());
        }
    }
}
