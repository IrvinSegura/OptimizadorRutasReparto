package com.irvinsegura.routeplanner.dispatch;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A message in the general conversation between the office and a driver. Published in the transaction that stored it.
 *
 * @param fromOffice the office wrote it, so the driver's phone is told; otherwise the driver did
 */
public record DriverMessagePosted(UUID organizationId, UUID driverId, LocalDate serviceDate, boolean fromOffice,
        String body) {
}
