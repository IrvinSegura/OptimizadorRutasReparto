package com.irvinsegura.routeplanner.fleet;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What other modules may read about the fleet. The organization must be bound.
 */
public interface FleetQueries {

    /**
     * The vehicles that go out on a day, each with its driver and hours: the availability saved for the day, or the
     * one the drivers' shifts suggest if none was saved.
     *
     * @param depotId only vehicles of this depot; null for all
     */
    List<AvailableVehicle> availabilityFor(LocalDate date, UUID depotId);

    Optional<DepotDetails> depot(UUID depotId);

    List<DepotDetails> activeDepots();

    /**
     * A driver who has not been archived.
     */
    Optional<DriverDetails> driver(UUID driverId);

    /**
     * The sales reps who have not been archived, by name: the people who visit stores to take their orders.
     */
    List<SalesRep> salesReps();

    /**
     * A sales rep who has not been archived; empty for a driver or an unknown id.
     */
    Optional<SalesRep> salesRep(UUID driverId);

    /**
     * @param homeDepot where the rep starts and ends the day; null when none is set or it was archived
     * @param shifts the days the rep works and the hours
     * @param maxWorkMinutes the longest day allowed, from leaving to returning
     */
    record SalesRep(UUID id, String fullName, String phone, DepotDetails homeDepot, Map<DayOfWeek, WorkHours> shifts,
            int maxWorkMinutes) {

        public SalesRep {
            shifts = Map.copyOf(shifts);
        }

        public boolean worksOn(DayOfWeek day) {
            return shifts.containsKey(day);
        }
    }

    record WorkHours(LocalTime starts, LocalTime ends) {
    }

    /**
     * The restricted zones each point lies in, edge included; points in none are left out.
     */
    Map<GeoPoint, List<ZoneRestriction>> restrictionsAt(Collection<GeoPoint> points);

    /**
     * The delivery zones as they are now, by name: the areas results are broken down by.
     */
    List<DeliveryZoneShape> deliveryZones();

    /**
     * @param color {@code #rrggbb}
     * @param area the polygon's corners in order, without repeating the first one
     */
    record DeliveryZoneShape(UUID id, String name, String color, List<GeoPoint> area) {

        public DeliveryZoneShape {
            area = List.copyOf(area);
        }
    }

    /**
     * @param blockedVehicleTypes vehicle types as {@link AvailableVehicle#type()} names them
     * @param from with {@code to}, the hours it holds; both null for the whole day. {@code from} after {@code to}
     *        runs past midnight.
     */
    record ZoneRestriction(UUID zoneId, String name, Set<String> blockedVehicleTypes, LocalTime from, LocalTime to) {

        public ZoneRestriction {
            blockedVehicleTypes = Set.copyOf(blockedVehicleTypes);
        }
    }

    record DriverDetails(UUID id, String fullName, String phone) {
    }

    record DepotDetails(UUID id, String name, String address, GeoPoint point, LocalTime loadingOpens,
            LocalTime loadingCloses) {
    }

    /**
     * @param capacity per capacity dimension of the organization, in base units (g, cm3, pieces)
     * @param fixedCostCents null to use the organization's default
     * @param costPerKmCents null to use the organization's default
     * @param co2GramsPerKm what it gives off per kilometer
     * @param returnDepot where it ends the day: its own depot unless the vehicle has another one to return to
     */
    record AvailableVehicle(
            UUID vehicleId,
            String vehicleName,
            String plate,
            String type,
            DepotDetails depot,
            List<Long> capacity,
            Set<VehicleSkill> skills,
            Long fixedCostCents,
            Long costPerKmCents,
            UUID driverId,
            String driverName,
            LocalTime starts,
            LocalTime ends,
            int maxWorkMinutes,
            long co2GramsPerKm,
            DepotDetails returnDepot) {

        public AvailableVehicle {
            capacity = List.copyOf(capacity);
            skills = Set.copyOf(skills);
        }
    }
}
