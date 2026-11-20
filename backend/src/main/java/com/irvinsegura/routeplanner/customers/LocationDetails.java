package com.irvinsegura.routeplanner.customers;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything planning needs about a place deliveries go to.
 *
 * @param point null until the address is placed on the map
 * @param confirmed whether the point is trusted for deliveries; an unconfirmed one waits for a person to review it
 * @param windows the hours the place receives deliveries on each day; a day without windows receives at any time
 * @param phone the customer's phone, null when unknown
 * @param email the customer's email, null when unknown
 * @param preferredDriverId the driver the place would rather see, null for anyone
 * @param preferredWindow the hours it would rather receive, null for any time
 * @param language what the customer reads notices in: {@code es} or {@code en}
 */
public record LocationDetails(
        UUID locationId,
        UUID customerId,
        String customerCode,
        String customerName,
        String label,
        String address,
        GeoPoint point,
        boolean confirmed,
        int serviceSeconds,
        Set<VehicleSkill> requiredSkills,
        Map<DayOfWeek, List<TimeWindow>> windows,
        String accessNotes,
        String phone,
        String email,
        UUID preferredDriverId,
        TimeWindow preferredWindow,
        String language) {

    public LocationDetails {
        requiredSkills = Set.copyOf(requiredSkills);
        windows = Map.copyOf(windows);
    }

    public List<TimeWindow> windowsOn(DayOfWeek day) {
        return windows.getOrDefault(day, List.of());
    }
}
