package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.domain.model.Facts;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatCell;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatKind;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.Rating;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Results as the panel reads them. Rates go from 0 to 1 and are null when there is nothing to divide by; minutes are
 * averages, late is positive.
 */
public final class AnalyticsViews {

    private AnalyticsViews() {
    }

    /**
     * @param onTimeRate delivered within their hours over delivered
     * @param otifRate on time and complete over visited (a failed stop is neither)
     * @param failureRate failed over visited
     * @param averageDelayMinutes delivered stops against their planned arrival
     * @param kmDeviation driven over planned on the routes both are known for, minus one: 0.08 is 8 % more
     * @param costPerDeliveryCents finished routes' cost over their delivered stops
     * @param eta how the first estimates given on the street held up
     * @param co2Kg CO2 of the finished routes whose vehicle's emissions are known; null when none is
     * @param co2Routes how many routes {@code co2Kg} covers
     */
    public record Kpis(long stops, long visited, long delivered, long failed, long pending, Double onTimeRate,
            Double otifRate, Double failureRate, Double averageDelayMinutes, long routes, long routesCompleted,
            long vehicles, double plannedKm, double plannedKmMeasured, double drivenKm, long measuredRoutes,
            Double kmDeviation, long costCents, Long costPerDeliveryCents, Double utilization, Double ratingAverage,
            long ratings, EtaAccuracy eta, Double co2Kg, long co2Routes) {
    }

    /**
     * The first estimate each stop got once its route started, against when it really arrived.
     *
     * @param measured stops with both
     * @param accurateRate arrived within {@code accurateMinutes} of it, either way, over measured
     * @param averageErrorMinutes how far from it, either way
     * @param averageBiasMinutes arrival minus estimate: positive means estimates run early, trucks arrive later
     */
    public record EtaAccuracy(long measured, Double accurateRate, Double averageErrorMinutes,
            Double averageBiasMinutes, long accurateMinutes) {
    }

    public record Summary(LocalDate from, LocalDate to, String currency, Kpis kpis, List<Day> days,
            List<ReasonCount> failureReasons) {

        public Summary {
            days = List.copyOf(days);
            failureReasons = List.copyOf(failureReasons);
        }
    }

    public record Day(LocalDate date, long routes, long visited, long delivered, long failed, Double onTimeRate,
            Double otifRate, Double etaAccurateRate) {
    }

    public record Driver(UUID driverId, String driverName, long routes, long visited, long delivered, long failed,
            Double onTimeRate, Double otifRate, Double failureRate, Double averageDelayMinutes, double plannedKm,
            double drivenKm, Double kmDeviation, Long costPerDeliveryCents, Double utilization, Double ratingAverage,
            long ratings, EtaAccuracy eta) {
    }

    /**
     * @param zoneId null for the stops outside every zone, with a null {@code name} and {@code color}
     */
    public record Zone(UUID zoneId, String name, String color, long routes, long stops, long visited,
            long delivered, long failed, Double onTimeRate, Double otifRate, Double failureRate,
            Double averageDelayMinutes, EtaAccuracy eta) {
    }

    static Zone zone(UUID zoneId, String name, String color, long routes, StopTotals stops) {
        return new Zone(zoneId, name, color, routes, stops.stops(), stops.visited(), stops.delivered(),
                stops.failed(), rate(stops.onTime(), stops.delivered()), rate(stops.otif(), stops.visited()),
                rate(stops.failed(), stops.visited()), minutes(stops.averageDelaySeconds()), eta(stops));
    }

    /**
     * @param averageServiceMinutes arrival to proof, against {@code plannedServiceMinutes} the catalog had
     */
    public record Customer(UUID locationId, String customerCode, String customerName, long visited,
            long delivered, long failed, long late, Double onTimeRate, Double failureRate,
            Double averageDelayMinutes, Double averageServiceMinutes, double plannedServiceMinutes,
            String topFailureReason, LocalDate lastVisit) {
    }

    /**
     * @param max the busiest cell, to scale the colors
     * @param total stops in every cell
     */
    public record Heatmap(HeatKind kind, List<HeatCell> cells, long max, long total) {

        public Heatmap {
            cells = List.copyOf(cells);
        }
    }

    static Summary summary(DateRange range, String currency, StopTotals stops, RouteTotals routes, Rating rating,
            List<Day> days, List<ReasonCount> reasons) {
        Kpis kpis = new Kpis(stops.stops(), stops.visited(), stops.delivered(), stops.failed(),
                stops.stops() - stops.visited(), rate(stops.onTime(), stops.delivered()),
                rate(stops.otif(), stops.visited()), rate(stops.failed(), stops.visited()),
                minutes(stops.averageDelaySeconds()), routes.routes(), routes.completed(), routes.vehicles(),
                km(routes.plannedMeters()), km(routes.plannedMetersMeasured()), km(routes.actualMeters()),
                routes.measuredRoutes(), deviation(routes), routes.costCents(),
                perDelivery(routes.costCents(), stops.deliveredOnCostedRoutes()), routes.averageUtilization(),
                rating == null ? null : rating.average(), rating == null ? 0 : rating.count(), eta(stops),
                routes.co2Routes() == 0 ? null : routes.co2Grams() / 1_000.0, routes.co2Routes());
        return new Summary(range.from(), range.to(), currency, kpis, days, reasons);
    }

    static Day day(DayTotals day) {
        StopTotals stops = day.stops();
        return new Day(day.date(), day.routes(), stops.visited(), stops.delivered(), stops.failed(),
                rate(stops.onTime(), stops.delivered()), rate(stops.otif(), stops.visited()),
                rate(stops.etaAccurate(), stops.etaMeasured()));
    }

    static Driver driver(DriverTotals driver, Rating rating) {
        StopTotals stops = driver.stops();
        RouteTotals routes = driver.routes();
        return new Driver(driver.driverId(), driver.driverName(), routes.routes(), stops.visited(), stops.delivered(),
                stops.failed(), rate(stops.onTime(), stops.delivered()), rate(stops.otif(), stops.visited()),
                rate(stops.failed(), stops.visited()), minutes(stops.averageDelaySeconds()),
                km(routes.plannedMeters()), km(routes.actualMeters()), deviation(routes),
                perDelivery(routes.costCents(), stops.deliveredOnCostedRoutes()), routes.averageUtilization(),
                rating == null ? null : rating.average(), rating == null ? 0 : rating.count(), eta(stops));
    }

    static EtaAccuracy eta(StopTotals stops) {
        return new EtaAccuracy(stops.etaMeasured(), rate(stops.etaAccurate(), stops.etaMeasured()),
                minutes(stops.averageEtaErrorSeconds()), minutes(stops.averageEtaBiasSeconds()),
                Facts.ETA_ACCURATE_SECONDS / 60);
    }

    static Customer customer(CustomerTotals customer) {
        return new Customer(customer.locationId(), customer.customerCode(), customer.customerName(),
                customer.visited(), customer.delivered(), customer.failed(), customer.late(),
                rate(customer.delivered() - customer.late(), customer.delivered()),
                rate(customer.failed(), customer.visited()), minutes(customer.averageDelaySeconds()),
                minutes(customer.averageServiceSeconds()), customer.plannedServiceSeconds() / 60.0,
                customer.topFailureReason(), customer.lastVisit());
    }

    static Double rate(long part, long whole) {
        return whole == 0 ? null : (double) part / whole;
    }

    static Double minutes(Double seconds) {
        return seconds == null ? null : seconds / 60.0;
    }

    static double km(long meters) {
        return meters / 1_000.0;
    }

    static Double deviation(RouteTotals routes) {
        return routes.measuredRoutes() == 0 || routes.plannedMetersMeasured() == 0 ? null
                : (double) routes.actualMeters() / routes.plannedMetersMeasured() - 1;
    }

    static Long perDelivery(long costCents, long delivered) {
        return delivered == 0 ? null : Math.round((double) costCents / delivered);
    }
}
