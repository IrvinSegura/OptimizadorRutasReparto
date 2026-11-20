package com.irvinsegura.routeplanner.analytics.domain.port;

import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.Rating;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopRow;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Writes a period's results as a spreadsheet: summary, days, drivers, customers and every stop.
 */
public interface ReportWorkbook {

    byte[] write(Report report);

    /**
     * @param rating the whole period's, null without any
     * @param driverRatings by driver id, those without any left out
     */
    record Report(String organizationName, LocalDate from, LocalDate to, Locale locale, ZoneId zone, String currency,
            StopTotals stops, RouteTotals routes, Rating rating, Map<UUID, Rating> driverRatings, List<DayTotals> days,
            List<ReasonCount> reasons, List<DriverTotals> drivers, List<CustomerTotals> customers,
            List<StopRow> rows) {
    }
}
