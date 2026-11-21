package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import java.time.LocalDate;

/**
 * The traffic that applies to a day's routes, for mid-day changes timed the way the optimizer times plans.
 */
final class TrafficHours {

    private TrafficHours() {
    }

    /** The factor of each hour of that day; null while traffic is off. The organization must be bound. */
    static double[] of(TrafficProfiles traffic, LocalDate serviceDate) {
        TrafficProfile profile = traffic.active();
        return profile.neutral() ? null : profile.hourly(serviceDate.getDayOfWeek());
    }
}
