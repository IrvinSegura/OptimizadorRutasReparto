package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An area some vehicle types may not drive into, such as a downtown closed to trucks during the day.
 *
 * @param area the polygon's corners in order, without repeating the first one at the end
 * @param restrictedFrom with {@code restrictedTo}, the hours the rule holds; both null for the whole day. A span
 *        that ends before it starts runs past midnight.
 */
public record RestrictedZone(UUID id, String name, List<GeoPoint> area, Set<VehicleType> blockedTypes,
        LocalTime restrictedFrom, LocalTime restrictedTo) {

    public static final int MAX_CORNERS = 200;

    public RestrictedZone {
        name = Fields.required(name, 80, "zone name");
        area = corners(area);
        if (blockedTypes == null || blockedTypes.isEmpty()) {
            throw new InvalidFleetException("Choose at least one vehicle type the zone keeps out");
        }
        blockedTypes = Set.copyOf(blockedTypes);
        if ((restrictedFrom == null) != (restrictedTo == null)) {
            throw new InvalidFleetException("Give both hours of the restriction, or neither for the whole day");
        }
        if (restrictedFrom != null && restrictedFrom.equals(restrictedTo)) {
            throw new InvalidFleetException("The restriction must start and end at different hours");
        }
    }

    /**
     * The corners of a zone's polygon, checked: at least three and at most {@link #MAX_CORNERS}, without the first
     * one repeated at the end.
     */
    static List<GeoPoint> corners(List<GeoPoint> area) {
        if (area == null || area.size() < 3) {
            throw new InvalidFleetException("Draw the zone with at least three corners");
        }
        if (area.size() > MAX_CORNERS) {
            throw new InvalidFleetException("A zone has at most %d corners".formatted(MAX_CORNERS));
        }
        List<GeoPoint> corners = List.copyOf(area);
        if (corners.getFirst().equals(corners.getLast())) {
            corners = corners.subList(0, corners.size() - 1);
            if (corners.size() < 3) {
                throw new InvalidFleetException("Draw the zone with at least three corners");
            }
        }
        return corners;
    }

    public boolean allDay() {
        return restrictedFrom == null;
    }
}
