package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;
import java.time.LocalDate;

/**
 * A driver cannot be added, or sent out on a day, with a license that has expired by then.
 */
public class LicenseExpiredException extends DomainException {

    public LicenseExpiredException(String driverName, LocalDate expiredOn) {
        super("LICENSE_EXPIRED", "The license of %s expired on %s".formatted(driverName, expiredOn));
    }
}
