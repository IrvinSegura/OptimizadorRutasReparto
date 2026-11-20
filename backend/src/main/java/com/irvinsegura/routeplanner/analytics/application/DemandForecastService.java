package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.DemandForecasts;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Accuracy;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Forecast;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.History;
import com.irvinsegura.routeplanner.analytics.domain.port.LearningRepository;
import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.orders.OrderQueries;
import com.irvinsegura.routeplanner.orders.OrderQueries.OrderedDemand;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orders that places will probably place, as suggestions: the dispatcher creates the order (where orders live) or
 * dismisses it for the day. With each list comes how well the forecast did over the last four weeks, so the
 * dispatcher can tell whether to trust it.
 */
@Service
public class DemandForecastService implements DemandForecasts {

    /** The days the forecast is measured on: the last four weeks before today. */
    public static final int BACKTEST_DAYS = 28;
    /** Further ahead, the days in between have not been ordered yet and would read as places that stopped. */
    public static final int MAX_DAYS_AHEAD = 7;

    private final OrderQueries orders;
    private final CustomerQueries customers;
    private final LearningRepository learning;
    private final Organizations organizations;
    private final Clock clock;

    DemandForecastService(OrderQueries orders, CustomerQueries customers, LearningRepository learning,
            Organizations organizations, Clock clock) {
        this.orders = orders;
        this.customers = customers;
        this.learning = learning;
        this.organizations = organizations;
        this.clock = clock;
    }

    /**
     * The places expected to order on the day that have not ordered yet, the surest first.
     *
     * @param date null for tomorrow
     */
    @Transactional(readOnly = true)
    public DemandSuggestions suggestions(LocalDate date) {
        OperatingSettings settings = settings();
        LocalDate today = LocalDate.now(clock.withZone(settings.timeZone()));
        LocalDate day = date == null ? today.plusDays(1) : date;
        checkDay(day, today);
        Map<UUID, History> histories = histories(today.minusDays(BACKTEST_DAYS), day, settings.dimensionCount());
        Set<UUID> ordered = new HashSet<>();
        orders.demandBetween(day, day).forEach(order -> ordered.add(order.locationId()));
        Set<UUID> dismissed = learning.dismissedDemand(day);
        List<Forecast> forecasts = DemandForecast.forecastAll(histories.values(), day).stream()
                .filter(forecast -> !ordered.contains(forecast.locationId()))
                .filter(forecast -> !dismissed.contains(forecast.locationId()))
                .toList();
        Map<UUID, LocationDetails> places = customers.activeLocations(
                forecasts.stream().map(Forecast::locationId).toList());
        List<DemandSuggestion> suggestions = new ArrayList<>();
        for (Forecast forecast : forecasts) {
            LocationDetails place = places.get(forecast.locationId());
            if (place != null) {
                suggestions.add(view(forecast, place));
            }
        }
        suggestions.sort(Comparator.comparing(DemandSuggestion::confidence)
                .thenComparing(DemandSuggestion::customerName)
                .thenComparing(DemandSuggestion::locationId));
        Accuracy accuracy = DemandForecast.backtest(histories.values(), today.minusDays(BACKTEST_DAYS),
                today.minusDays(1), 0);
        return new DemandSuggestions(day, settings.capacityDimensions(), settings.capacityUnits(), suggestions,
                AccuracyView.of(accuracy, settings.capacityDimensions().getFirst()));
    }

    /**
     * Hides the place's suggestion for that day; it shows again on the next day the place is expected.
     */
    @Transactional
    public void dismiss(UUID locationId, LocalDate date, UUID dismissedBy) {
        OperatingSettings settings = settings();
        LocalDate today = LocalDate.now(clock.withZone(settings.timeZone()));
        checkDay(date, today);
        boolean expected = DemandForecast.forecastAll(histories(date, date, settings.dimensionCount()).values(), date)
                .stream()
                .anyMatch(forecast -> forecast.locationId().equals(locationId));
        if (!expected) {
            throw new DemandSuggestionNotFoundException();
        }
        learning.dismissDemand(locationId, date, dismissedBy, clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, ExpectedOrder> expected(LocalDate date, Collection<UUID> locationIds) {
        if (locationIds.isEmpty()) {
            return Map.of();
        }
        OperatingSettings settings = settings();
        Set<UUID> wanted = new HashSet<>(locationIds);
        Map<UUID, History> histories = histories(date, date, settings.dimensionCount());
        Map<UUID, ExpectedOrder> expected = new HashMap<>();
        // Every place counts toward which weekdays anyone orders on; only the wanted ones are answered
        for (Forecast forecast : DemandForecast.forecastAll(histories.values(), date)) {
            if (wanted.contains(forecast.locationId())) {
                expected.put(forecast.locationId(), new ExpectedOrder(forecast.locationId(), forecast.quantities(),
                        forecast.method().name(), forecast.confidence().name()));
            }
        }
        return expected;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, ExpectedOrder> expectedAll(LocalDate date) {
        OperatingSettings settings = settings();
        Set<UUID> dismissed = learning.dismissedDemand(date);
        Map<UUID, ExpectedOrder> expected = new HashMap<>();
        for (Forecast forecast : DemandForecast.forecastAll(histories(date, date, settings.dimensionCount()).values(),
                date)) {
            if (!dismissed.contains(forecast.locationId())) {
                expected.put(forecast.locationId(), new ExpectedOrder(forecast.locationId(), forecast.quantities(),
                        forecast.method().name(), forecast.confidence().name()));
            }
        }
        return expected;
    }

    // Each place's orders from the forecast window of the earliest day to the day before the latest
    private Map<UUID, History> histories(LocalDate earliest, LocalDate latest, int dimensions) {
        Map<UUID, List<Map.Entry<LocalDate, List<Long>>>> byPlace = new LinkedHashMap<>();
        Map<UUID, UUID> customerOf = new HashMap<>();
        for (OrderedDemand order : orders.demandBetween(earliest.minusDays(DemandForecast.HISTORY_DAYS),
                latest.minusDays(1))) {
            byPlace.computeIfAbsent(order.locationId(), id -> new ArrayList<>())
                    .add(new AbstractMap.SimpleImmutableEntry<>(order.serviceDate(), order.demand()));
            customerOf.put(order.locationId(), order.customerId());
        }
        Map<UUID, History> histories = new LinkedHashMap<>();
        byPlace.forEach((location, placed) -> histories.put(location, new History(location,
                customerOf.get(location), DemandForecast.byDay(placed, dimensions))));
        return histories;
    }

    private static void checkDay(LocalDate day, LocalDate today) {
        if (day == null || day.isBefore(today) || day.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
            throw new InvalidForecastDayException();
        }
    }

    private OperatingSettings settings() {
        return organizations.operatingSettings(TenantContext.requireOrganizationId());
    }

    private static DemandSuggestion view(Forecast forecast, LocationDetails place) {
        return new DemandSuggestion(place.locationId(), place.customerId(), place.customerCode(),
                place.customerName(), place.label(), forecast.date(), forecast.method().name(),
                forecast.confidence(), forecast.quantities(), forecast.cadenceWeeks(), forecast.weeksSeen(),
                forecast.weeksOrdered(), forecast.intervalDays(), forecast.lastOrder(), forecast.daysSinceLast());
    }

    /**
     * @param dimensions the organization's capacity dimensions, in the order of each suggestion's quantities;
     *        {@code units}, their base units
     * @param accuracy how the forecast did over the last four weeks
     */
    public record DemandSuggestions(LocalDate date, List<String> dimensions, List<String> units,
            List<DemandSuggestion> suggestions, AccuracyView accuracy) {
    }

    /**
     * @param method WEEKDAY or INTERMITTENT
     * @param confidence HIGH, MEDIUM or LOW
     * @param quantities what to order, per capacity dimension in base units
     * @param cadenceWeeks for WEEKDAY, 1 weekly or 2 every other week
     * @param weeksSeen for WEEKDAY, of the last weeks of this weekday (its own ones for a fortnightly habit) how many
     *        the place was ordering by; {@code weeksOrdered}, on how many it ordered
     * @param intervalDays for INTERMITTENT, the usual days between its orders
     */
    public record DemandSuggestion(UUID locationId, UUID customerId, String customerCode, String customerName,
            String label, LocalDate date, String method, DemandForecast.Confidence confidence, List<Long> quantities,
            int cadenceWeeks, int weeksSeen, int weeksOrdered, double intervalDays, LocalDate lastOrder,
            int daysSinceLast) {
    }

    /**
     * @param precision of the place-days it expected, the share that ordered
     * @param recall of the place-days that ordered, the share it expected
     * @param wape quantity missed or overshot over the quantity ordered, on {@code dimension};
     *        {@code naiveWape}, the same for repeating what each place ordered a week before
     */
    public record AccuracyView(LocalDate from, LocalDate to, String dimension, int suggested, int ordered, int hits,
            Double precision, Double recall, Double wape, Double naiveWape) {

        static AccuracyView of(Accuracy accuracy, String dimension) {
            return new AccuracyView(accuracy.from(), accuracy.to(), dimension, accuracy.suggested(),
                    accuracy.ordered(), accuracy.hits(), round(accuracy.precision()), round(accuracy.recall()),
                    round(accuracy.wape()), round(accuracy.naiveWape()));
        }

        private static Double round(Double share) {
            return share == null ? null : Math.round(share * 1000) / 1000.0;
        }
    }

    static class InvalidForecastDayException extends DomainException {

        InvalidForecastDayException() {
            super("INVALID_FORECAST_DAY",
                    "Forecasts are for today up to %d days ahead".formatted(MAX_DAYS_AHEAD));
        }
    }

    static class DemandSuggestionNotFoundException extends NotFoundException {

        DemandSuggestionNotFoundException() {
            super("SUGGESTION_NOT_FOUND", "That place is not expected to order that day");
        }
    }
}
