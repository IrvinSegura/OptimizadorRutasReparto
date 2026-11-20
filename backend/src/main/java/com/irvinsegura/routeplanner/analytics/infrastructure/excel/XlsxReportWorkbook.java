package com.irvinsegura.routeplanner.analytics.infrastructure.excel;

import com.irvinsegura.routeplanner.analytics.domain.model.Totals.CustomerTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DayTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.DriverTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.Rating;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.ReasonCount;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.RouteTotals;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopRow;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.StopTotals;
import com.irvinsegura.routeplanner.analytics.domain.port.ReportWorkbook;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * The period's results as an .xlsx with one sheet per view. Numbers stay numbers (rates as percentages, money in the
 * organization's currency, times as dates) so the workbook can be sorted and charted. Written in streaming, so a
 * quarter of stops does not sit in memory.
 */
@Component
class XlsxReportWorkbook implements ReportWorkbook {

    // Rows kept in memory per sheet while streaming
    private static final int WINDOW = 200;

    @Override
    public byte[] write(Report report) {
        WorkbookLabels l = WorkbookLabels.of(report.locale());
        try (SXSSFWorkbook book = new SXSSFWorkbook(WINDOW)) {
            Styles styles = new Styles(book, report.currency());
            summary(book.createSheet(l.summarySheet()), report, l, styles);
            days(book.createSheet(l.daysSheet()), report, l, styles);
            drivers(book.createSheet(l.driversSheet()), report, l, styles);
            customers(book.createSheet(l.customersSheet()), report, l, styles);
            stops(book.createSheet(l.stopsSheet()), report, l, styles);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the results workbook", e);
        }
    }

    private static void summary(Sheet sheet, Report report, WorkbookLabels l, Styles s) {
        Row title = sheet.createRow(0);
        text(title, 0, report.organizationName() + " · " + l.title(), s.title);
        Row period = sheet.createRow(1);
        text(period, 0, l.period(), s.muted);
        date(period, 1, report.from(), s.date);
        date(period, 2, report.to(), s.date);

        StopTotals stops = report.stops();
        RouteTotals routes = report.routes();
        Rating rating = report.rating();
        int r = 3;
        header(sheet.createRow(r++), s, l.indicator(), l.value());
        r = line(sheet, r, l.routes(), routes.routes(), s.integer);
        r = line(sheet, r, l.routesCompleted(), routes.completed(), s.integer);
        r = line(sheet, r, l.vehicles(), routes.vehicles(), s.integer);
        r = line(sheet, r, l.stops(), stops.stops(), s.integer);
        r = line(sheet, r, l.visited(), stops.visited(), s.integer);
        r = line(sheet, r, l.delivered(), stops.delivered(), s.integer);
        r = line(sheet, r, l.failed(), stops.failed(), s.integer);
        r = line(sheet, r, l.onTime(), rate(stops.onTime(), stops.delivered()), s.percent);
        r = line(sheet, r, l.otif(), rate(stops.otif(), stops.visited()), s.percent);
        r = line(sheet, r, l.failureRate(), rate(stops.failed(), stops.visited()), s.percent);
        r = line(sheet, r, l.averageDelay(), minutes(stops.averageDelaySeconds()), s.decimal);
        r = line(sheet, r, l.etaAccurate(), rate(stops.etaAccurate(), stops.etaMeasured()), s.percent);
        r = line(sheet, r, l.etaError(), minutes(stops.averageEtaErrorSeconds()), s.decimal);
        r = line(sheet, r, l.etaBias(), minutes(stops.averageEtaBiasSeconds()), s.decimal);
        r = line(sheet, r, l.plannedKm(), routes.plannedMeters() / 1000.0, s.decimal);
        r = line(sheet, r, l.plannedKmMeasured(), routes.plannedMetersMeasured() / 1000.0, s.decimal);
        r = line(sheet, r, l.drivenKm(), routes.actualMeters() / 1000.0, s.decimal);
        r = line(sheet, r, l.cost(), routes.costCents() / 100.0, s.money);
        r = line(sheet, r, l.costPerDelivery(), stops.deliveredOnCostedRoutes() == 0 ? null
                : routes.costCents() / 100.0 / stops.deliveredOnCostedRoutes(), s.money);
        r = line(sheet, r, l.utilization(), routes.averageUtilization(), s.percent);
        r = line(sheet, r, l.rating(), rating == null ? null : rating.average(), s.decimal);
        r = line(sheet, r, l.ratings(), rating == null ? 0 : rating.count(), s.integer);

        r++;
        header(sheet.createRow(r++), s, l.failureReason(), l.failed());
        for (ReasonCount reason : report.reasons()) {
            Row row = sheet.createRow(r++);
            text(row, 0, l.reason(reason.reason()), null);
            number(row, 1, reason.count(), s.integer);
        }
        widths(sheet, 42, 16, 16);
    }

    private static int line(Sheet sheet, int r, String label, Number value, CellStyle style) {
        Row row = sheet.createRow(r);
        text(row, 0, label, null);
        number(row, 1, value, style);
        return r + 1;
    }

    private static void days(SXSSFSheet sheet, Report report, WorkbookLabels l, Styles s) {
        header(sheet.createRow(0), s, l.date(), l.routes(), l.visited(), l.delivered(), l.failed(), l.onTime(),
                l.otif());
        int r = 1;
        for (DayTotals day : report.days()) {
            StopTotals stops = day.stops();
            Row row = sheet.createRow(r++);
            date(row, 0, day.date(), s.date);
            number(row, 1, day.routes(), s.integer);
            number(row, 2, stops.visited(), s.integer);
            number(row, 3, stops.delivered(), s.integer);
            number(row, 4, stops.failed(), s.integer);
            number(row, 5, rate(stops.onTime(), stops.delivered()), s.percent);
            number(row, 6, rate(stops.otif(), stops.visited()), s.percent);
        }
        finish(sheet, 7, r);
        widths(sheet, 14, 10, 12, 12, 12, 12, 12);
    }

    private static void drivers(SXSSFSheet sheet, Report report, WorkbookLabels l, Styles s) {
        header(sheet.createRow(0), s, l.driver(), l.routes(), l.visited(), l.delivered(), l.failed(), l.onTime(),
                l.otif(), l.averageDelay(), l.plannedKm(), l.drivenKm(), l.costPerDelivery(), l.utilization(),
                l.rating(), l.ratings());
        int r = 1;
        Map<java.util.UUID, Rating> ratings = report.driverRatings();
        for (DriverTotals driver : report.drivers()) {
            StopTotals stops = driver.stops();
            RouteTotals routes = driver.routes();
            Rating rating = ratings.get(driver.driverId());
            Row row = sheet.createRow(r++);
            text(row, 0, driver.driverName(), null);
            number(row, 1, routes.routes(), s.integer);
            number(row, 2, stops.visited(), s.integer);
            number(row, 3, stops.delivered(), s.integer);
            number(row, 4, stops.failed(), s.integer);
            number(row, 5, rate(stops.onTime(), stops.delivered()), s.percent);
            number(row, 6, rate(stops.otif(), stops.visited()), s.percent);
            number(row, 7, minutes(stops.averageDelaySeconds()), s.decimal);
            number(row, 8, routes.plannedMeters() / 1000.0, s.decimal);
            number(row, 9, routes.measuredRoutes() == 0 ? null : routes.actualMeters() / 1000.0, s.decimal);
            number(row, 10, stops.deliveredOnCostedRoutes() == 0 ? null
                    : routes.costCents() / 100.0 / stops.deliveredOnCostedRoutes(), s.money);
            number(row, 11, routes.averageUtilization(), s.percent);
            number(row, 12, rating == null ? null : rating.average(), s.decimal);
            number(row, 13, rating == null ? 0 : rating.count(), s.integer);
        }
        finish(sheet, 14, r);
        widths(sheet, 26, 9, 10, 11, 10, 11, 10, 13, 12, 12, 14, 12, 12, 12);
    }

    private static void customers(SXSSFSheet sheet, Report report, WorkbookLabels l, Styles s) {
        header(sheet.createRow(0), s, l.code(), l.customer(), l.visited(), l.delivered(), l.failed(), l.late(),
                l.onTime(), l.averageDelay(), l.serviceMinutes(), l.plannedServiceMinutes(), l.topReason(),
                l.lastVisit());
        int r = 1;
        for (CustomerTotals customer : report.customers()) {
            Row row = sheet.createRow(r++);
            text(row, 0, customer.customerCode(), null);
            text(row, 1, customer.customerName(), null);
            number(row, 2, customer.visited(), s.integer);
            number(row, 3, customer.delivered(), s.integer);
            number(row, 4, customer.failed(), s.integer);
            number(row, 5, customer.late(), s.integer);
            number(row, 6, rate(customer.delivered() - customer.late(), customer.delivered()), s.percent);
            number(row, 7, minutes(customer.averageDelaySeconds()), s.decimal);
            number(row, 8, minutes(customer.averageServiceSeconds()), s.decimal);
            number(row, 9, customer.plannedServiceSeconds() / 60.0, s.decimal);
            text(row, 10, customer.topFailureReason() == null ? null : l.reason(customer.topFailureReason()), null);
            date(row, 11, customer.lastVisit(), s.date);
        }
        finish(sheet, 12, r);
        widths(sheet, 12, 30, 10, 11, 10, 10, 11, 13, 13, 13, 22, 13);
    }

    private static void stops(SXSSFSheet sheet, Report report, WorkbookLabels l, Styles s) {
        header(sheet.createRow(0), s, l.date(), l.driver(), l.vehicle(), l.code(), l.customer(), l.status(),
                l.plannedArrival(), l.arrived(), l.completed(), l.onTime(), l.inFull(), l.delayMinutes(),
                l.failureReason(), l.serviceMinutes(), l.firstEta(), l.etaErrorMinutes());
        ZoneId zone = report.zone();
        int r = 1;
        for (StopRow stop : report.rows()) {
            Row row = sheet.createRow(r++);
            date(row, 0, stop.serviceDate(), s.date);
            text(row, 1, stop.driverName(), null);
            text(row, 2, stop.vehicleName(), null);
            text(row, 3, stop.customerCode(), null);
            text(row, 4, stop.customerName(), null);
            text(row, 5, l.status(stop.status()), null);
            time(row, 6, stop.plannedArrival(), zone, s.time);
            time(row, 7, stop.arrivedAt(), zone, s.time);
            time(row, 8, stop.completedAt(), zone, s.time);
            text(row, 9, yesNo(stop.onTime(), l), null);
            text(row, 10, yesNo(stop.inFull(), l), null);
            number(row, 11, stop.delaySeconds() == null ? null : stop.delaySeconds() / 60.0, s.decimal);
            text(row, 12, stop.failureReason() == null ? null : l.reason(stop.failureReason()), null);
            number(row, 13, stop.actualServiceSeconds() == null ? null : stop.actualServiceSeconds() / 60.0,
                    s.decimal);
            time(row, 14, stop.firstEta(), zone, s.time);
            number(row, 15, stop.etaErrorSeconds() == null ? null : stop.etaErrorSeconds() / 60.0, s.decimal);
        }
        finish(sheet, 16, r);
        widths(sheet, 12, 22, 16, 12, 28, 18, 10, 10, 10, 10, 11, 12, 22, 13, 12, 13);
    }

    // ---- Cells

    private static void header(Row row, Styles s, String... labels) {
        for (int i = 0; i < labels.length; i++) {
            text(row, i, labels[i], s.header);
        }
    }

    private static void finish(SXSSFSheet sheet, int columns, int rows) {
        sheet.createFreezePane(0, 1);
        if (rows > 1) {
            sheet.setAutoFilter(new CellRangeAddress(0, rows - 1, 0, columns - 1));
        }
    }

    private static void widths(Sheet sheet, int... characters) {
        for (int i = 0; i < characters.length; i++) {
            sheet.setColumnWidth(i, characters[i] * 256);
        }
    }

    private static void text(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(value);
        }
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private static void number(Row row, int column, Number value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(value.doubleValue());
        }
        cell.setCellStyle(style);
    }

    private static void date(Row row, int column, LocalDate value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(value);
        }
        cell.setCellStyle(style);
    }

    private static void time(Row row, int column, Instant value, ZoneId zone, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(LocalDateTime.ofInstant(value, zone));
        }
        cell.setCellStyle(style);
    }

    private static String yesNo(Boolean value, WorkbookLabels l) {
        return value == null ? null : value ? l.yes() : l.no();
    }

    private static Double rate(long part, long whole) {
        return whole == 0 ? null : (double) part / whole;
    }

    private static Double minutes(Double seconds) {
        return seconds == null ? null : seconds / 60.0;
    }

    private static final class Styles {

        final CellStyle title;
        final CellStyle muted;
        final CellStyle header;
        final CellStyle integer;
        final CellStyle decimal;
        final CellStyle percent;
        final CellStyle money;
        final CellStyle date;
        final CellStyle time;

        Styles(SXSSFWorkbook book, String currency) {
            DataFormat format = book.createDataFormat();
            Font bold = book.createFont();
            bold.setBold(true);
            Font big = book.createFont();
            big.setBold(true);
            big.setFontHeightInPoints((short) 14);
            Font grey = book.createFont();
            grey.setColor(IndexedColors.GREY_50_PERCENT.getIndex());

            title = book.createCellStyle();
            title.setFont(big);
            muted = book.createCellStyle();
            muted.setFont(grey);
            header = book.createCellStyle();
            header.setFont(bold);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setBorderBottom(BorderStyle.THIN);
            header.setWrapText(true);
            integer = numeric(book, format, "#,##0");
            decimal = numeric(book, format, "#,##0.0");
            percent = numeric(book, format, "0.0%");
            money = numeric(book, format, "#,##0.00 \"" + currency + "\"");
            date = numeric(book, format, "yyyy-mm-dd");
            time = numeric(book, format, "hh:mm");
        }

        private static CellStyle numeric(SXSSFWorkbook book, DataFormat format, String pattern) {
            CellStyle style = book.createCellStyle();
            style.setDataFormat(format.getFormat(pattern));
            return style;
        }
    }
}
