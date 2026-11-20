package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatCell;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatKind;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.Rating;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneArea;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneTotals;
import com.irvinsegura.routeplanner.analytics.domain.port.FactRepository;
import com.irvinsegura.routeplanner.analytics.domain.port.ReportWorkbook;
import com.irvinsegura.routeplanner.analytics.domain.port.ReportWorkbook.Report;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.FleetQueries.DeliveryZoneShape;
import com.irvinsegura.routeplanner.notifications.DeliveryRatings;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The results of a period, read from the facts. The organization must be bound.
 */
@Service
public class AnalyticsService {

    /** A quarter, give or take: longer periods go to the workbook month by month. */
    public static final int MAX_DAYS = 93;

    static final int CUSTOMER_LIMIT = 200;
    static final int HEAT_LIMIT = 5_000;
    static final int ROW_LIMIT = 100_000;

    private final FactRepository facts;
    private final DeliveryRatings ratings;
    private final Organizations organizations;
    private final ReportWorkbook workbook;
    private final FleetQueries fleet;

    AnalyticsService(FactRepository facts, DeliveryRatings ratings, Organizations organizations,
            ReportWorkbook workbook, FleetQueries fleet) {
        this.fleet = fleet;
        this.facts = facts;
        this.ratings = ratings;
        this.organizations = organizations;
        this.workbook = workbook;
    }

    @Transactional(readOnly = true)
    public AnalyticsViews.Summary summary(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        OperatingSettings settings = settings();
        StopTotals stops = facts.stopTotals(range.from(), range.to());
        RouteTotals routes = facts.routeTotals(range.from(), range.to());
        Rating rating = overall(ratings.ratingsBetween(range.from(), range.to()));
        List<AnalyticsViews.Day> days = facts.byDay(range.from(), range.to()).stream()
                .map(AnalyticsViews::day).toList();
        List<ReasonCount> reasons = facts.failureReasons(range.from(), range.to());
        return AnalyticsViews.summary(range, settings.currency(), stops, routes, rating, days, reasons);
    }

    @Transactional(readOnly = true)
    public List<AnalyticsViews.Driver> drivers(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        Map<UUID, Rating> byDriver = driverRatings(range);
        return facts.byDriver(range.from(), range.to()).stream()
                .map(driver -> AnalyticsViews.driver(driver, byDriver.get(driver.driverId())))
                .toList();
    }

    /**
     * The same results by delivery zone, in the zones' order and with every zone, plus the stops outside all of them
     * last. Without zones there is nothing to break down.
     */
    @Transactional(readOnly = true)
    public List<AnalyticsViews.Zone> zones(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        List<DeliveryZoneShape> zones = fleet.deliveryZones();
        if (zones.isEmpty()) {
            return List.of();
        }
        Map<UUID, ZoneTotals> totals = new HashMap<>();
        ZoneTotals outside = null;
        for (ZoneTotals zone : facts.byZone(range.from(), range.to(),
                zones.stream().map(zone -> new ZoneArea(zone.id(), zone.area())).toList())) {
            if (zone.zoneId() == null) {
                outside = zone;
            } else {
                totals.put(zone.zoneId(), zone);
            }
        }
        List<AnalyticsViews.Zone> views = new ArrayList<>();
        for (DeliveryZoneShape zone : zones) {
            ZoneTotals found = totals.get(zone.id());
            views.add(AnalyticsViews.zone(zone.id(), zone.name(), zone.color(), found == null ? 0 : found.routes(),
                    found == null ? StopTotals.NONE : found.stops()));
        }
        if (outside != null) {
            views.add(AnalyticsViews.zone(null, null, null, outside.routes(), outside.stops()));
        }
        return views;
    }

    @Transactional(readOnly = true)
    public List<AnalyticsViews.Customer> customers(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        return facts.byCustomer(range.from(), range.to(), CUSTOMER_LIMIT).stream()
                .map(AnalyticsViews::customer).toList();
    }

    @Transactional(readOnly = true)
    public AnalyticsViews.Heatmap heatmap(LocalDate from, LocalDate to, HeatKind kind) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        List<HeatCell> cells = facts.heat(range.from(), range.to(), kind, HEAT_LIMIT);
        return new AnalyticsViews.Heatmap(kind, cells, cells.stream().mapToLong(HeatCell::count).max().orElse(0),
                cells.stream().mapToLong(HeatCell::count).sum());
    }

    /** The period as an Excel workbook: summary, days, drivers, customers and every stop. */
    @Transactional(readOnly = true)
    public byte[] workbook(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_DAYS);
        UUID organizationId = TenantContext.requireOrganizationId();
        OperatingSettings settings = settings();
        List<DeliveryRatings.Rating> given = ratings.ratingsBetween(range.from(), range.to());
        StopTotals stops = facts.stopTotals(range.from(), range.to());
        RouteTotals routes = facts.routeTotals(range.from(), range.to());
        List<DayTotals> days = facts.byDay(range.from(), range.to());
        List<DriverTotals> drivers = facts.byDriver(range.from(), range.to());
        List<CustomerTotals> customers = facts.byCustomer(range.from(), range.to(), ROW_LIMIT);
        return workbook.write(new Report(organizations.nameOf(organizationId), range.from(), range.to(),
                settings.locale(), settings.timeZone(), settings.currency(), stops, routes, overall(given),
                driverRatings(range), days, facts.failureReasons(range.from(), range.to()), drivers, customers,
                facts.stopRows(range.from(), range.to(), ROW_LIMIT)));
    }

    private Map<UUID, Rating> driverRatings(DateRange range) {
        Map<UUID, UUID> drivers = facts.driversOfRoutes(range.from(), range.to());
        Map<UUID, List<DeliveryRatings.Rating>> byDriver = new HashMap<>();
        for (DeliveryRatings.Rating rating : ratings.ratingsBetween(range.from(), range.to())) {
            UUID driver = drivers.get(rating.routeId());
            if (driver != null) {
                byDriver.computeIfAbsent(driver, key -> new ArrayList<>()).add(rating);
            }
        }
        Map<UUID, Rating> result = new HashMap<>();
        byDriver.forEach((driver, given) -> result.put(driver, overall(given)));
        return result;
    }

    private static Rating overall(List<DeliveryRatings.Rating> given) {
        if (given.isEmpty()) {
            return null;
        }
        return new Rating(given.stream().mapToInt(DeliveryRatings.Rating::score).average().orElseThrow(),
                given.size());
    }

    private OperatingSettings settings() {
        return organizations.operatingSettings(TenantContext.requireOrganizationId());
    }
}
