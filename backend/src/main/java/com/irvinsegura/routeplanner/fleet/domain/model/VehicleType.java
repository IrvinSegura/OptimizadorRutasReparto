package com.irvinsegura.routeplanner.fleet.domain.model;

import java.math.BigDecimal;

public enum VehicleType {
    MOTORCYCLE(FuelType.GASOLINE, "3.5"),
    VAN(FuelType.GASOLINE, "12"),
    TRUCK_3_5T(FuelType.DIESEL, "16"),
    TRUCK_10T(FuelType.DIESEL, "28");

    private final FuelType usualFuel;
    private final BigDecimal usualPer100Km;

    VehicleType(FuelType usualFuel, String usualPer100Km) {
        this.usualFuel = usualFuel;
        this.usualPer100Km = new BigDecimal(usualPer100Km);
    }

    /** What a vehicle of this type usually burns, for one entered without it. */
    public FuelType usualFuel() {
        return usualFuel;
    }

    /** A typical urban consumption of this type, in the unit of {@link #usualFuel()}, per 100 km. */
    public BigDecimal usualPer100Km() {
        return usualPer100Km;
    }
}
