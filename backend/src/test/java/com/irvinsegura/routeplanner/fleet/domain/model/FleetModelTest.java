package com.irvinsegura.routeplanner.fleet.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FleetModelTest {

    private static final UUID DEPOT = UUID.randomUUID();
    private static final List<GeoPoint> TRIANGLE = List.of(new GeoPoint(25.68, -100.31), new GeoPoint(25.69, -100.30),
            new GeoPoint(25.67, -100.29));

    @Test
    void aVehicleTakesItsTypesUsualFuelAndConsumption() {
        Vehicle truck = vehicle(VehicleType.TRUCK_3_5T, List.of(3_500_000L, 120L), null, null, null);

        assertThat(truck.fuelType()).isEqualTo(FuelType.DIESEL);
        assertThat(truck.fuelPer100Km()).isEqualByComparingTo("16.00");
        // 16 l per 100 km at 2,680 g of CO2 per liter
        assertThat(truck.co2GramsPerKm()).isEqualTo(429);
        assertThat(truck.plate()).isEqualTo("NL-123-A");
    }

    @Test
    void anotherFuelNeedsItsOwnConsumptionWithinBounds() {
        assertThatThrownBy(() -> vehicle(VehicleType.VAN, List.of(1L), FuelType.ELECTRIC, null, null))
                .isInstanceOf(InvalidFleetException.class);
        assertThat(vehicle(VehicleType.VAN, List.of(1L), FuelType.ELECTRIC, new BigDecimal("18.456"), null)
                .fuelPer100Km()).isEqualByComparingTo("18.46");
        assertThatThrownBy(() -> vehicle(VehicleType.VAN, List.of(1L), null, BigDecimal.ZERO, null))
                .isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> vehicle(VehicleType.VAN, List.of(1L), null, new BigDecimal("200.01"), null))
                .isInstanceOf(InvalidFleetException.class);
    }

    @Test
    void everyCapacityIsPositive() {
        assertThatThrownBy(() -> vehicle(VehicleType.VAN, List.of(), null, null, null))
                .isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> vehicle(VehicleType.VAN, List.of(100L, 0L), null, null, null))
                .isInstanceOf(InvalidFleetException.class);
    }

    @Test
    void returningToTheDepotItLeftFromIsTheDefault() {
        UUID other = UUID.randomUUID();
        Vehicle sameDepot = vehicle(VehicleType.VAN, List.of(1L), null, null, DEPOT);
        Vehicle elsewhere = vehicle(VehicleType.VAN, List.of(1L), null, null, other);

        assertThat(sameDepot.returnDepotId()).isNull();
        assertThat(sameDepot.endDepotId()).isEqualTo(DEPOT);
        assertThat(elsewhere.endDepotId()).isEqualTo(other);
        assertThat(elsewhere.uses(other)).isTrue();
        assertThat(elsewhere.uses(DEPOT)).isTrue();
        assertThat(elsewhere.uses(UUID.randomUUID())).isFalse();
    }

    @Test
    void namesAndCostsStayWithinTheirLimits() {
        assertThatThrownBy(() -> new Vehicle(UUID.randomUUID(), " ", "NL-1", VehicleType.VAN, List.of(1L), Set.of(),
                DEPOT, null, null, VehicleStatus.ACTIVE, null, null, null)).isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> new Vehicle(UUID.randomUUID(), "Van", "NL-1", VehicleType.VAN, List.of(1L), Set.of(),
                DEPOT, -1L, null, VehicleStatus.ACTIVE, null, null, null)).isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> new Vehicle(UUID.randomUUID(), "Van", "NL-1", VehicleType.VAN, List.of(1L), Set.of(),
                DEPOT, null, 100_000_001L, VehicleStatus.ACTIVE, null, null, null))
                .isInstanceOf(InvalidFleetException.class);
    }

    @Test
    void aZoneIsAPolygonThatKeepsSomeVehicleTypesOut() {
        List<GeoPoint> closed = new ArrayList<>(TRIANGLE);
        closed.add(TRIANGLE.getFirst());

        // A ring closed on its first corner is the same zone
        assertThat(zone(closed, Set.of(VehicleType.TRUCK_10T), null, null).area()).isEqualTo(TRIANGLE);
        assertThat(zone(TRIANGLE, Set.of(VehicleType.TRUCK_10T), null, null).allDay()).isTrue();
        assertThatThrownBy(() -> zone(TRIANGLE.subList(0, 2), Set.of(VehicleType.TRUCK_10T), null, null))
                .isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> zone(List.of(TRIANGLE.get(0), TRIANGLE.get(1), TRIANGLE.get(0)),
                Set.of(VehicleType.TRUCK_10T), null, null)).isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> zone(TRIANGLE, Set.of(), null, null)).isInstanceOf(InvalidFleetException.class);
    }

    @Test
    void aZoneIsRestrictedAllDayOrBetweenTwoDifferentHours() {
        LocalTime seven = LocalTime.of(7, 0);

        assertThat(zone(TRIANGLE, Set.of(VehicleType.VAN), seven, LocalTime.of(10, 0)).allDay()).isFalse();
        assertThatThrownBy(() -> zone(TRIANGLE, Set.of(VehicleType.VAN), seven, null))
                .isInstanceOf(InvalidFleetException.class);
        assertThatThrownBy(() -> zone(TRIANGLE, Set.of(VehicleType.VAN), seven, seven))
                .isInstanceOf(InvalidFleetException.class);
        // Overnight restrictions (22:00 to 06:00) are allowed
        assertThat(zone(TRIANGLE, Set.of(VehicleType.VAN), LocalTime.of(22, 0), LocalTime.of(6, 0)).allDay())
                .isFalse();
    }

    private static Vehicle vehicle(VehicleType type, List<Long> capacity, FuelType fuel, BigDecimal per100Km,
            UUID returnDepot) {
        return new Vehicle(UUID.randomUUID(), "Camión 1", " nl-123-a ", type, capacity, Set.of(), DEPOT, null, null,
                VehicleStatus.ACTIVE, fuel, per100Km, returnDepot);
    }

    private static RestrictedZone zone(List<GeoPoint> area, Set<VehicleType> blocked, LocalTime from, LocalTime to) {
        return new RestrictedZone(UUID.randomUUID(), "Centro", area, blocked, from, to);
    }
}
