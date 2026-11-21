package com.irvinsegura.routeplanner.dispatch.domain.model;

/** What the driver checks on the truck before leaving. */
public enum CheckItem {
    TIRES,
    LIGHTS,
    BRAKES,
    /** Oil, coolant and the other fluids. */
    FLUIDS,
    FUEL,
    /** Registration, insurance and permits on board. */
    DOCUMENTS,
    /** The box is clean, closed and its doors lock. */
    CARGO_AREA
}
