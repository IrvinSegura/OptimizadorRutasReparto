package com.irvinsegura.routeplanner.customers.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class LocationNotFoundException extends NotFoundException {

    public LocationNotFoundException() {
        super("LOCATION_NOT_FOUND", "Customer location not found");
    }
}
