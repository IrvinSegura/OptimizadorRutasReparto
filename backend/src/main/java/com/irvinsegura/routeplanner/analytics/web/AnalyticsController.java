package com.irvinsegura.routeplanner.analytics.web;

import com.irvinsegura.routeplanner.analytics.application.AnalyticsService;
import com.irvinsegura.routeplanner.analytics.application.AnalyticsViews;
import com.irvinsegura.routeplanner.analytics.application.FactRefresher;
import com.irvinsegura.routeplanner.analytics.domain.model.Totals.HeatKind;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Results of a period, from one day to another (both included, at most {@value AnalyticsService#MAX_DAYS} days).
 */
@RestController
@RequestMapping("/api/v1/analytics")
@Tag(name = "Analytics")
@SecurityRequirement(name = "bearerAuth")
class AnalyticsController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AnalyticsService analytics;
    private final FactRefresher refresher;

    AnalyticsController(AnalyticsService analytics, FactRefresher refresher) {
        this.analytics = analytics;
        this.refresher = refresher;
    }

    @GetMapping("/summary")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Deliveries on time, OTIF, failures, kilometers, cost, utilization and ratings, with the days")
    AnalyticsViews.Summary summary(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.summary(from, to);
    }

    @GetMapping("/drivers")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The same results by driver, the busiest first")
    List<AnalyticsViews.Driver> drivers(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.drivers(from, to);
    }

    @GetMapping("/zones")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The same results by delivery zone, with the stops outside every zone last")
    List<AnalyticsViews.Zone> zones(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.zones(from, to);
    }

    @GetMapping("/customers")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Results by customer place, those with the most failed and late visits first")
    List<AnalyticsViews.Customer> customers(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.customers(from, to);
    }

    @GetMapping("/heatmap")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Where deliveries, failures or late deliveries happened, counted in cells of about 100 m")
    AnalyticsViews.Heatmap heatmap(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "DELIVERIES") HeatKind kind) {
        return analytics.heatmap(from, to, kind);
    }

    @GetMapping("/export.xlsx")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "The period as an Excel workbook: summary, days, drivers, customers and every stop")
    ResponseEntity<byte[]> export(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        byte[] body = analytics.workbook(from, to);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("resultados-%s-a-%s.xlsx".formatted(from, to)).build().toString())
                .body(body);
    }

    @PostMapping("/refresh")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Build the period's facts again from dispatch; normally they follow every change on their own")
    RefreshResult refresh(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        DateRange range = DateRange.of(from, to, AnalyticsService.MAX_DAYS);
        return new RefreshResult(refresher.refreshDays(range.from(), range.to()));
    }

    record RefreshResult(int routes) {
    }
}
