package com.irvinsegura.routeplanner.customers.application;

import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.GeocodeStatus;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * What the panel shows about customers.
 */
public final class CustomerViews {

    private CustomerViews() {
    }

    public record CustomerView(UUID id, String code, String name, String contactName, String phone, String email,
            String language, List<LocationView> locations) {

        static CustomerView of(Customer customer, List<CustomerLocation> locations) {
            return new CustomerView(customer.id(), customer.code(), customer.name(), customer.contactName(),
                    customer.phone(), customer.email(), customer.language(),
                    locations.stream().map(LocationView::of).toList());
        }
    }

    /**
     * @param mainLocation null for a customer without active locations
     */
    public record CustomerSummary(UUID id, String code, String name, String phone, LocationView mainLocation) {
    }

    public record LocationView(
            UUID id,
            UUID customerId,
            String label,
            String addressLine,
            String neighborhood,
            String postalCode,
            String city,
            String state,
            String formattedAddress,
            Double latitude,
            Double longitude,
            GeocodeStatus geocodeStatus,
            Double geocodeConfidence,
            int serviceMinutes,
            String accessNotes,
            Set<VehicleSkill> requiredSkills,
            Map<DayOfWeek, List<TimeWindow>> windows,
            UUID preferredDriverId,
            TimeWindow preferredWindow) {

        static LocationView of(CustomerLocation location) {
            return new LocationView(location.id(), location.customerId(), location.label(),
                    location.address().line(), location.address().neighborhood(), location.address().postalCode(),
                    location.address().city(), location.address().state(), location.address().formatted(),
                    location.point() == null ? null : location.point().latitude(),
                    location.point() == null ? null : location.point().longitude(),
                    location.geocodeStatus(), location.geocodeConfidence(),
                    Math.round(location.serviceSeconds() / 60f), location.accessNotes(),
                    new TreeSet<>(location.requiredSkills()), location.windows().days(),
                    location.preferences().preferredDriverId(), location.preferences().preferredWindow());
        }
    }

    /**
     * A location waiting for a person to check its point, with whose it is.
     */
    public record ReviewItem(String customerCode, String customerName, LocationView location) {
    }
}
