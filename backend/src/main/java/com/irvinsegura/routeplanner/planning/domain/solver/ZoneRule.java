package com.irvinsegura.routeplanner.planning.domain.solver;

import java.util.Set;

/**
 * A restricted zone a visit lies in: the vehicle types that may not enter it, and when. Times are seconds since local
 * midnight; {@code from == to} restricts the whole day.
 *
 * @param blockedTypes vehicle types as the fleet names them, such as {@code TRUCK}
 */
public record ZoneRule(String zoneId, Set<String> blockedTypes, long from, long to) {

    public ZoneRule {
        blockedTypes = Set.copyOf(blockedTypes);
    }

    /** Whether a vehicle of that type arriving at {@code time} breaks the rule. */
    public boolean blocks(String vehicleType, long time) {
        return vehicleType != null && blockedTypes.contains(vehicleType) && activeAt(time);
    }

    /** Whether the restriction holds at that time; a span past midnight ({@code from > to}) wraps around. */
    public boolean activeAt(long time) {
        if (from == to) {
            return true;
        }
        long t = Math.floorMod(time, 86_400L);
        return from < to ? t >= from && t < to : t >= from || t < to;
    }
}
