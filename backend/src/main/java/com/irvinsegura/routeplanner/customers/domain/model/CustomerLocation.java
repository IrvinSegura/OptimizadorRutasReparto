package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.Set;
import java.util.UUID;

/**
 * A place a customer receives deliveries: a store, or one branch of a chain.
 *
 * @param point null until geocoded or placed on the map
 * @param geocodeConfidence how sure the geocoder was, from 0 to 1; null when a person placed or typed the point
 * @param serviceSeconds how long a delivery takes once the truck has parked
 * @param preferences the driver and hours the place would rather have; never null
 */
public record CustomerLocation(
        UUID id,
        UUID customerId,
        String label,
        Address address,
        GeoPoint point,
        GeocodeStatus geocodeStatus,
        Double geocodeConfidence,
        int serviceSeconds,
        String accessNotes,
        Set<VehicleSkill> requiredSkills,
        WeeklyWindows windows,
        DeliveryPreferences preferences) {

    public static final String MAIN_LABEL = "Principal";
    public static final int DEFAULT_SERVICE_SECONDS = 600;
    public static final int MIN_SERVICE_SECONDS = 60;
    public static final int MAX_SERVICE_SECONDS = 4 * 3600;

    public CustomerLocation {
        label = label == null || label.isBlank() ? MAIN_LABEL : label.strip();
        accessNotes = Customer.blankToNull(accessNotes);
        requiredSkills = Set.copyOf(requiredSkills);
        preferences = preferences == null ? DeliveryPreferences.NONE : preferences;
        if (label.length() > 60) {
            throw new InvalidCustomerException("The location label is too long (at most 60 characters)");
        }
        if (accessNotes != null && accessNotes.length() > 500) {
            throw new InvalidCustomerException("Access notes are too long (at most 500 characters)");
        }
        if (serviceSeconds < MIN_SERVICE_SECONDS || serviceSeconds > MAX_SERVICE_SECONDS) {
            throw new InvalidCustomerException("Service time must be between 1 minute and 4 hours");
        }
        if (point == null && geocodeStatus == GeocodeStatus.CONFIRMED) {
            throw new IllegalArgumentException("A confirmed location has a point");
        }
    }

    /**
     * A new location: confirmed if the point came with it, otherwise waiting to be geocoded and reviewed.
     */
    public static CustomerLocation create(UUID id, UUID customerId, String label, Address address, GeoPoint point,
            int serviceSeconds, String accessNotes, Set<VehicleSkill> requiredSkills, WeeklyWindows windows) {
        return new CustomerLocation(id, customerId, label, address, point,
                point == null ? GeocodeStatus.NEEDS_REVIEW : GeocodeStatus.CONFIRMED, null, serviceSeconds,
                accessNotes, requiredSkills, windows, DeliveryPreferences.NONE);
    }

    /**
     * New details. A new point confirms the location; a new address without a point sends it back to review.
     */
    public CustomerLocation edited(String label, Address address, GeoPoint point, int serviceSeconds,
            String accessNotes, Set<VehicleSkill> requiredSkills, WeeklyWindows windows) {
        if (point != null) {
            return new CustomerLocation(id, customerId, label, address, point, GeocodeStatus.CONFIRMED, null,
                    serviceSeconds, accessNotes, requiredSkills, windows, preferences);
        }
        boolean moved = !address.equals(this.address);
        return new CustomerLocation(id, customerId, label, address, moved ? null : this.point,
                moved ? GeocodeStatus.NEEDS_REVIEW : geocodeStatus, moved ? null : geocodeConfidence,
                serviceSeconds, accessNotes, requiredSkills, windows, preferences);
    }

    /** A person placed it on the map. */
    public CustomerLocation placedAt(GeoPoint newPoint) {
        return new CustomerLocation(id, customerId, label, address, newPoint, GeocodeStatus.CONFIRMED, null,
                serviceSeconds, accessNotes, requiredSkills, windows, preferences);
    }

    /** The geocoder found it; an imprecise result keeps it in review with the point as a suggestion. */
    public CustomerLocation geocoded(GeoPoint newPoint, double confidence, boolean precise) {
        return new CustomerLocation(id, customerId, label, address, newPoint,
                precise ? GeocodeStatus.CONFIRMED : GeocodeStatus.NEEDS_REVIEW, confidence, serviceSeconds,
                accessNotes, requiredSkills, windows, preferences);
    }

    /** How long a visit takes, as learned from past visits or set by hand. */
    public CustomerLocation withServiceSeconds(int newServiceSeconds) {
        return new CustomerLocation(id, customerId, label, address, point, geocodeStatus, geocodeConfidence,
                newServiceSeconds, accessNotes, requiredSkills, windows, preferences);
    }

    public CustomerLocation withPreferences(DeliveryPreferences newPreferences) {
        return new CustomerLocation(id, customerId, label, address, point, geocodeStatus, geocodeConfidence,
                serviceSeconds, accessNotes, requiredSkills, windows, newPreferences);
    }

    public boolean needsGeocoding() {
        return point == null && geocodeStatus == GeocodeStatus.NEEDS_REVIEW;
    }
}
