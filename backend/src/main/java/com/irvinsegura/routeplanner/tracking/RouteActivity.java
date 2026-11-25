package com.irvinsegura.routeplanner.tracking;

import java.util.UUID;

/**
 * Something about a route changed: its truck moved, its estimates were refreshed or dispatch changed it. A hint for
 * whoever shows the route live; published synchronously, never stored, and frequent, so listeners must be cheap.
 */
public record RouteActivity(UUID organizationId, UUID routeId) {
}
