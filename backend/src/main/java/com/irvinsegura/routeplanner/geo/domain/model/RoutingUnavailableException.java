package com.irvinsegura.routeplanner.geo.domain.model;

import com.irvinsegura.routeplanner.shared.domain.UnavailableException;

public class RoutingUnavailableException extends UnavailableException {

    public RoutingUnavailableException(String detail) {
        super("ROUTING_UNAVAILABLE", "The routing engine did not answer: " + detail);
    }
}
