package com.irvinsegura.routeplanner.organizations.domain.model;

/**
 * A way of measuring what a vehicle carries. Each organization picks the ones that matter to it (a water distributor
 * counts jugs, a beverage distributor kilograms and boxes). Quantities are whole numbers of the base unit, so the
 * optimizer never works with decimals.
 */
public enum CapacityDimension {
    WEIGHT("g"),
    VOLUME("cm3"),
    BOXES("pcs"),
    PALLETS("pcs"),
    UNITS("pcs");

    private final String baseUnit;

    CapacityDimension(String baseUnit) {
        this.baseUnit = baseUnit;
    }

    public String baseUnit() {
        return baseUnit;
    }
}
