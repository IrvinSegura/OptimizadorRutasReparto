package com.irvinsegura.routeplanner.organizations.domain.model;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.HashSet;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * How an organization operates. Planning reads the time zone, capacity dimensions and costs; the driver app and
 * tracking read the delivery rules. Money is in cents of {@link #currency}.
 *
 * @param geofenceRadiusMeters   a delivery recorded farther than this from the customer is flagged for review
 * @param windowToleranceMinutes how late an arrival may be and still count as inside the customer's window
 * @param locationRetentionDays  how long drivers' GPS positions are kept
 */
public record OrganizationSettings(
        UUID organizationId,
        ZoneId timeZone,
        Currency currency,
        Locale locale,
        List<CapacityDimension> capacityDimensions,
        long costPerKmCents,
        long costPerHourCents,
        long vehicleFixedCostCents,
        int geofenceRadiusMeters,
        int windowToleranceMinutes,
        boolean requirePhoto,
        boolean requireSignature,
        boolean cashOnDelivery,
        int locationRetentionDays,
        Instant updatedAt) {

    public static final int MAX_CAPACITY_DIMENSIONS = 4;
    public static final long MAX_COST_CENTS = 100_000_000;
    public static final int MIN_GEOFENCE_METERS = 50;
    public static final int MAX_GEOFENCE_METERS = 2_000;
    public static final int MAX_WINDOW_TOLERANCE_MINUTES = 120;
    public static final int MIN_RETENTION_DAYS = 7;
    public static final int MAX_RETENTION_DAYS = 365;

    public static final String DEFAULT_TIME_ZONE = "America/Mexico_City";

    public OrganizationSettings {
        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(timeZone);
        Objects.requireNonNull(currency);
        Objects.requireNonNull(locale);
        Objects.requireNonNull(updatedAt);
        if (capacityDimensions == null || capacityDimensions.isEmpty()
                || capacityDimensions.size() > MAX_CAPACITY_DIMENSIONS
                // Not contains(null): immutable lists such as List.of(...) throw on it
                || capacityDimensions.stream().anyMatch(Objects::isNull)
                || new HashSet<>(capacityDimensions).size() != capacityDimensions.size()) {
            throw new InvalidSettingsException(
                    "Choose between 1 and %d different capacity dimensions".formatted(MAX_CAPACITY_DIMENSIONS));
        }
        capacityDimensions = List.copyOf(capacityDimensions);
        requireCost(costPerKmCents, "costPerKmCents");
        requireCost(costPerHourCents, "costPerHourCents");
        requireCost(vehicleFixedCostCents, "vehicleFixedCostCents");
        requireRange(geofenceRadiusMeters, MIN_GEOFENCE_METERS, MAX_GEOFENCE_METERS, "geofenceRadiusMeters");
        requireRange(windowToleranceMinutes, 0, MAX_WINDOW_TOLERANCE_MINUTES, "windowToleranceMinutes");
        requireRange(locationRetentionDays, MIN_RETENTION_DAYS, MAX_RETENTION_DAYS, "locationRetentionDays");
    }

    /**
     * Settings for a new organization in Mexico: pesos, Spanish, weight and boxes, and costs that are a reasonable
     * starting point for a small delivery truck.
     */
    public static OrganizationSettings defaultsFor(UUID organizationId, String timeZone, Instant now) {
        return new OrganizationSettings(organizationId, zone(timeZone), Currency.getInstance("MXN"),
                Locale.forLanguageTag("es-MX"), List.of(CapacityDimension.WEIGHT, CapacityDimension.BOXES),
                800, 12_000, 50_000, 300, 10, true, false, true, 90, now);
    }

    /**
     * @param timeZone an IANA name; empty means {@value #DEFAULT_TIME_ZONE}
     */
    public static ZoneId zone(String timeZone) {
        String value = timeZone == null || timeZone.isBlank() ? DEFAULT_TIME_ZONE : timeZone.strip();
        try {
            return ZoneId.of(value);
        } catch (DateTimeException e) {
            throw new InvalidSettingsException("Unknown time zone: use an IANA name such as " + DEFAULT_TIME_ZONE);
        }
    }

    public static Currency currency(String code) {
        try {
            return Currency.getInstance(code == null ? "" : code.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidSettingsException("Unknown currency: use an ISO 4217 code such as MXN");
        }
    }

    public static Locale locale(String tag) {
        Locale locale;
        try {
            locale = new Locale.Builder().setLanguageTag(tag == null ? "" : tag.strip()).build();
        } catch (IllformedLocaleException e) {
            throw new InvalidSettingsException("Not a valid locale: use a language tag such as es-MX");
        }
        if (locale.getLanguage().isEmpty()) {
            throw new InvalidSettingsException("The locale needs a language, e.g. es-MX");
        }
        return locale;
    }

    private static void requireCost(long cents, String field) {
        if (cents < 0 || cents > MAX_COST_CENTS) {
            throw new InvalidSettingsException("%s must be between 0 and %d".formatted(field, MAX_COST_CENTS));
        }
    }

    private static void requireRange(int value, int min, int max, String field) {
        if (value < min || value > max) {
            throw new InvalidSettingsException("%s must be between %d and %d".formatted(field, min, max));
        }
    }
}
