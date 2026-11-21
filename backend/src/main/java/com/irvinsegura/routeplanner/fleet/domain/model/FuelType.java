package com.irvinsegura.routeplanner.fleet.domain.model;

/**
 * What a vehicle runs on, with the CO2 that burning one unit of it gives off: liters for liquid fuels, kWh for
 * electric. Combustion factors are the usual tank-to-wheel ones (GHG Protocol); electricity uses the Mexican grid's
 * emission factor (CRE 2024, 0.438 t CO2e/MWh), since the plant burns what the truck does not.
 */
public enum FuelType {
    DIESEL(2_680),
    GASOLINE(2_310),
    LPG(1_610),
    ELECTRIC(438);

    private final long co2GramsPerUnit;

    FuelType(long co2GramsPerUnit) {
        this.co2GramsPerUnit = co2GramsPerUnit;
    }

    public long co2GramsPerUnit() {
        return co2GramsPerUnit;
    }
}
