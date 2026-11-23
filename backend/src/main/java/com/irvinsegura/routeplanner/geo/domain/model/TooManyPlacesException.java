package com.irvinsegura.routeplanner.geo.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

/**
 * A travel matrix for more places than one server holds in memory alongside the solvers.
 */
public class TooManyPlacesException extends DomainException {

    public TooManyPlacesException(int places, int max) {
        super("TOO_MANY_PLACES", "%d different places is more than the %d one plan can hold; split the day by depot"
                .formatted(places, max));
    }
}
