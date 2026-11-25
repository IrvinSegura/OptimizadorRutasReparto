package com.irvinsegura.routeplanner.sales.domain.model;

import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.InvalidSalesRequestException;
import java.time.LocalTime;
import java.util.List;

/**
 * When stores get their suggested order. The day before a delivery day, at {@code sendAt}, every store the forecast
 * expects with at least {@code minConfidence} is sent its order; it can answer until {@code respondBy} that same day.
 * Both are in the organization's time zone.
 *
 * @param minConfidence HIGH (only the surest), MEDIUM (the surest and the likely) or LOW (every store expected)
 */
public record AutoOrderSettings(boolean enabled, LocalTime sendAt, LocalTime respondBy, String minConfidence) {

    /** From the surest to the least sure, as the forecast names them. */
    public static final List<String> CONFIDENCES = List.of("HIGH", "MEDIUM", "LOW");

    public AutoOrderSettings {
        if (sendAt == null || respondBy == null) {
            throw new InvalidSalesRequestException("INVALID_AUTO_ORDER_SETTINGS",
                    "Both the time to send and the time to answer by are required");
        }
        sendAt = sendAt.withSecond(0).withNano(0);
        respondBy = respondBy.withSecond(0).withNano(0);
        if (!respondBy.isAfter(sendAt)) {
            throw new InvalidSalesRequestException("INVALID_AUTO_ORDER_SETTINGS",
                    "Stores answer after the offers go out: the time to answer by is later than the time to send");
        }
        if (!CONFIDENCES.contains(minConfidence)) {
            throw new InvalidSalesRequestException("INVALID_AUTO_ORDER_SETTINGS",
                    "The minimum confidence is one of " + CONFIDENCES);
        }
    }

    /** Off, sending at four in the afternoon for answers until nine at night, to the surest and likely stores. */
    public static AutoOrderSettings defaults() {
        return new AutoOrderSettings(false, LocalTime.of(16, 0), LocalTime.of(21, 0), "MEDIUM");
    }

    /** Whether a forecast with that confidence is sure enough to send. */
    public boolean accepts(String confidence) {
        int rank = CONFIDENCES.indexOf(confidence);
        return rank >= 0 && rank <= CONFIDENCES.indexOf(minConfidence);
    }
}
