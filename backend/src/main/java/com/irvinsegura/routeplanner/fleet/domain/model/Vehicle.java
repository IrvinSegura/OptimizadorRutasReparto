package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * @param capacity what it carries per capacity dimension of the organization, in base units
 * @param fixedCostCents cost of taking it out for a day; null uses the organization's
 * @param costPerKmCents fuel and wear; null uses the organization's
 * @param fuelType null takes the usual one of its type
 * @param fuelPer100Km liters (kWh for electric) per 100 km; null takes the usual one of its type
 * @param returnDepotId where it ends the day when that is not where it loads; null returns to {@code depotId}
 */
public record Vehicle(UUID id, String name, String plate, VehicleType type, List<Long> capacity,
        Set<VehicleSkill> skills, UUID depotId, Long fixedCostCents, Long costPerKmCents, VehicleStatus status,
        FuelType fuelType, BigDecimal fuelPer100Km, UUID returnDepotId) {

    public static final BigDecimal MAX_FUEL_PER_100_KM = new BigDecimal("200");

    public Vehicle {
        name = Fields.required(name, 60, "vehicle name");
        plate = Fields.required(plate, 15, "plate").toUpperCase(java.util.Locale.ROOT);
        capacity = List.copyOf(capacity);
        skills = Set.copyOf(skills);
        if (type == null || status == null || depotId == null) {
            throw new InvalidFleetException("A vehicle needs a type, a status and a depot");
        }
        // Returning where it left is the default, not a second depot
        if (depotId.equals(returnDepotId)) {
            returnDepotId = null;
        }
        if (capacity.isEmpty() || capacity.stream().anyMatch(value -> value == null || value <= 0)) {
            throw new InvalidFleetException("Every capacity must be a positive number");
        }
        Fields.checkCost(fixedCostCents, "fixed cost");
        Fields.checkCost(costPerKmCents, "cost per km");
        if (fuelType == null) {
            fuelType = type.usualFuel();
        }
        if (fuelPer100Km == null) {
            // The type's usual figure is for its usual fuel: an electric van does not burn 12 kWh per 100 km
            if (fuelType != type.usualFuel()) {
                throw new InvalidFleetException("Give the consumption of a vehicle with another fuel");
            }
            fuelPer100Km = type.usualPer100Km();
        }
        if (fuelPer100Km.signum() <= 0 || fuelPer100Km.compareTo(MAX_FUEL_PER_100_KM) > 0) {
            throw new InvalidFleetException("The consumption must be more than 0 and at most 200 per 100 km");
        }
        fuelPer100Km = fuelPer100Km.setScale(2, RoundingMode.HALF_UP);
    }

    public boolean active() {
        return status == VehicleStatus.ACTIVE;
    }

    /** Where it ends the day. */
    public UUID endDepotId() {
        return returnDepotId == null ? depotId : returnDepotId;
    }

    /** Whether it loads at the depot or ends its day there. */
    public boolean uses(UUID depot) {
        return depotId.equals(depot) || depot.equals(returnDepotId);
    }

    /** The CO2 it gives off per kilometer, rounded to the gram. */
    public long co2GramsPerKm() {
        return fuelPer100Km.multiply(BigDecimal.valueOf(fuelType.co2GramsPerUnit()))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }
}
