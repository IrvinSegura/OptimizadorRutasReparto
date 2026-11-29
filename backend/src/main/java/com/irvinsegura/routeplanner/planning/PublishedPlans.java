package com.irvinsegura.routeplanner.planning;

import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The routes of a published plan, as dispatch turns them into work for the drivers. Times are seconds since local
 * midnight of the service date; quantities follow the plan's capacity dimensions; money is in cents. The organization
 * must be bound.
 */
public interface PublishedPlans {

    /**
     * Empty if the scenario does not exist or is not published (it may have been withdrawn meanwhile).
     */
    Optional<PublishedPlan> published(UUID scenarioId);

    /**
     * What bounds the routes of a scenario in any state, to check a stop added to one of them later. Empty if the
     * scenario does not exist.
     */
    Optional<PlanLimits> limits(UUID scenarioId);

    /**
     * @param windowToleranceMinutes how late after a window closes still counts as on time under the scenario's
     *        weight profile
     * @param shifts by vehicle id
     */
    record PlanLimits(List<String> dimensions, int windowToleranceMinutes, Map<UUID, ShiftLimits> shifts) {

        public PlanLimits {
            dimensions = List.copyOf(dimensions);
            shifts = Map.copyOf(shifts);
        }
    }

    /**
     * @param endsAt when the vehicle must be back, in seconds since local midnight
     * @param skills the vehicle's skills, as {@link com.irvinsegura.routeplanner.shared.domain.VehicleSkill} names
     * @param vehicleType the vehicle's type when the plan was made; null in plans made before it was kept
     * @param co2GramsPerKm what the vehicle gave off per km when the plan was made; 0 in plans made before it was kept
     */
    record ShiftLimits(List<Long> capacity, long endsAt, int maxWorkMinutes, Set<String> skills, String vehicleType,
            long co2GramsPerKm) {

        public ShiftLimits {
            capacity = List.copyOf(capacity);
            skills = Set.copyOf(skills);
        }
    }

    /**
     * @param publishedAt when it was published this time: routes of the scenario created before belong to an earlier
     *                    publication that was withdrawn
     */
    record PublishedPlan(UUID scenarioId, LocalDate serviceDate, Instant publishedAt, List<String> dimensions,
                         List<PublishedRoute> routes) {

        public PublishedPlan {
            dimensions = List.copyOf(dimensions);
            routes = List.copyOf(routes);
        }
    }

    /**
     * A vehicle that has stops; unused vehicles are left out.
     *
     * <p>{@code returnDepot} is where it ends the day when that is not where it loads; null returns there.
     */
    record PublishedRoute(
            UUID vehicleId,
            String vehicleName,
            String plate,
            UUID driverId,
            String driverName,
            UUID depotId,
            String depotName,
            double depotLatitude,
            double depotLongitude,
            PublishedDepot returnDepot,
            long leavesAt,
            long returnsAt,
            long distanceMeters,
            List<PublishedStop> stops) {

        public PublishedRoute {
            stops = List.copyOf(stops);
        }
    }

    record PublishedDepot(UUID id, String name, double latitude, double longitude) {
    }

    /**
     * @param windows empty receives at any time
     * @param phone null if unknown
     * @param accessNotes null if none
     */
    record PublishedStop(
            int sequence,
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
            String phone,
            String accessNotes,
            long amountDueCents,
            List<String> notes,
            long arrivesAt,
            long departsAt) {

        public PublishedStop {
            orderIds = List.copyOf(orderIds);
            orderRefs = List.copyOf(orderRefs);
            windows = List.copyOf(windows);
            delivery = List.copyOf(delivery);
            pickup = List.copyOf(pickup);
            notes = List.copyOf(notes);
        }
    }
}
