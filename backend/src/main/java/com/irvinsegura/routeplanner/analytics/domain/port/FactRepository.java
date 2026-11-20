package com.irvinsegura.routeplanner.analytics.domain.port;

import com.irvinsegura.routeplanner.analytics.domain.model.Facts.RouteFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.StopFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneArea;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ZoneTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatCell;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatKind;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopRow;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The read model of reports. Every period is from one day to another, both included. The organization must be bound.
 */
public interface FactRepository {

    /** Puts the route's facts in place of those it had: stops no longer on it go away. */
    void replace(RouteFact route, List<StopFact> stops, Instant refreshedAt);

    void deleteRoute(UUID routeId);

    /**
     * Waits until no other transaction is rebuilding the route's facts and keeps others waiting until this one ends,
     * so an older reading of the route can never be the last one written.
     */
    void lockRoute(UUID routeId);

    Set<UUID> routeIdsBetween(LocalDate from, LocalDate to);

    StopTotals stopTotals(LocalDate from, LocalDate to);

    RouteTotals routeTotals(LocalDate from, LocalDate to);

    /** Every day of the period that had a route, oldest first. */
    List<DayTotals> byDay(LocalDate from, LocalDate to);

    /** Most common first. */
    List<ReasonCount> failureReasons(LocalDate from, LocalDate to);

    /** Most stops visited first. */
    List<DriverTotals> byDriver(LocalDate from, LocalDate to);

    /** Stops by the zone they fall in, plus a row without zone for the rest; only groups with stops. */
    List<ZoneTotals> byZone(LocalDate from, LocalDate to, List<ZoneArea> zones);

    /** The places with the most failed and late visits first, then the most visited. */
    List<CustomerTotals> byCustomer(LocalDate from, LocalDate to, int limit);

    /** Busiest first. */
    List<HeatCell> heat(LocalDate from, LocalDate to, HeatKind kind, int limit);

    /** By day, driver and planned arrival. */
    List<StopRow> stopRows(LocalDate from, LocalDate to, int limit);

    /** The driver of every route of the period. */
    Map<UUID, UUID> driversOfRoutes(LocalDate from, LocalDate to);
}
