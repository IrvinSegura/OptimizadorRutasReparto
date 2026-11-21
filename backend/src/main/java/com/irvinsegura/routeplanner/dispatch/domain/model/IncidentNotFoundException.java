package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class IncidentNotFoundException extends NotFoundException {

    public IncidentNotFoundException() {
        super("INCIDENT_NOT_FOUND", "Incident not found");
    }
}
