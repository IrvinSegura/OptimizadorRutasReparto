package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class FleetItemNotFoundException extends NotFoundException {

    public FleetItemNotFoundException(String what) {
        super(what.toUpperCase(java.util.Locale.ROOT) + "_NOT_FOUND", what.substring(0, 1).toUpperCase()
                + what.substring(1).toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " not found");
    }
}
