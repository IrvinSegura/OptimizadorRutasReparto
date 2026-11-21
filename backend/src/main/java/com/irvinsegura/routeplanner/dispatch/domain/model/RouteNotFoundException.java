package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

public class RouteNotFoundException extends NotFoundException {

    public RouteNotFoundException() {
        super("ROUTE_NOT_FOUND", "Route not found");
    }
}
