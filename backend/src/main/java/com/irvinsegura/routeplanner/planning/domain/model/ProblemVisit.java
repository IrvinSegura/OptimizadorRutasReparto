package com.irvinsegura.routeplanner.planning.domain.model;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The orders of one location delivered in a single stop.
 *
 * @param windows the hours it receives on the service date; empty receives at any time
 * @param priority NORMAL, HIGH or MUST_DELIVER: the highest of its orders
 * @param phone who to call at the place; null if unknown
 * @param accessNotes how to get in or unload; null if none
 * @param amountDueCents what the driver collects for all its orders; 0 when nothing is paid on delivery
 * @param notes each order's notes as "reference: note", only orders that have one
 * @param preferredDriverId the driver the place would rather see, only when that driver works the day
 * @param preferredWindow the hours it would rather receive; null for any time
 * @param zones the restricted zones it lies in
 */
public record ProblemVisit(
        String id,
        List<UUID> orderIds,
        List<String> orderRefs,
        UUID locationId,
        String customerCode,
        String customerName,
        String address,
        double latitude,
        double longitude,
        List<TimeWindow> windows,
        int serviceSeconds,
        List<Long> delivery,
        List<Long> pickup,
        String priority,
        Set<VehicleSkill> requiredSkills,
        String phone,
        String accessNotes,
        Long amountDueCents,
        List<String> notes,
        UUID preferredDriverId,
        TimeWindow preferredWindow,
        List<ProblemZone> zones) {

    // Snapshots taken before these fields existed have none of them
    public ProblemVisit {
        amountDueCents = amountDueCents == null ? 0 : amountDueCents;
        notes = notes == null ? List.of() : List.copyOf(notes);
        zones = zones == null ? List.of() : List.copyOf(zones);
    }

    public ProblemVisit(String id, List<UUID> orderIds, List<String> orderRefs, UUID locationId,
            String customerCode, String customerName, String address, double latitude, double longitude,
            List<TimeWindow> windows, int serviceSeconds, List<Long> delivery, List<Long> pickup, String priority,
            Set<VehicleSkill> requiredSkills, String phone, String accessNotes, Long amountDueCents,
            List<String> notes) {
        this(id, orderIds, orderRefs, locationId, customerCode, customerName, address, latitude, longitude,
                windows, serviceSeconds, delivery, pickup, priority, requiredSkills, phone, accessNotes,
                amountDueCents, notes, null, null, List.of());
    }
}
