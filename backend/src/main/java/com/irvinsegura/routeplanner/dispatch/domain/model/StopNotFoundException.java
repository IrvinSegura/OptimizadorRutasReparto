package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class StopNotFoundException extends NotFoundException {

    public StopNotFoundException() {
        super("STOP_NOT_FOUND", "Stop not found");
    }
}
