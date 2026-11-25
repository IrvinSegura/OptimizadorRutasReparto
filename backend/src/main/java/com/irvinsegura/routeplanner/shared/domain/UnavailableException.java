package com.irvinsegura.routeplanner.shared.domain;

/**
 * A service the request depends on (the routing engine, a geocoder) cannot be reached right now: answered with
 * 503, so clients know a retry later may work.
 */
public abstract class UnavailableException extends DomainException {

    protected UnavailableException(String code, String message) {
        super(code, message);
    }
}
