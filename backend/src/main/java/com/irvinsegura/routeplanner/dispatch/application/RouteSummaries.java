package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.RouteSummary;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository.ChangeReceipt;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the summary of one route out of the proofs and incidents loaded for several routes at once.
 */
final class RouteSummaries {

    private RouteSummaries() {
    }

    static RouteSummary of(Route route, List<Stop> stops, Map<UUID, Proof> proofs, List<Incident> incidents,
            List<RouteBreak> breaks, ChangeReceipt receipt, Instant now) {
        Map<UUID, Proof> own = new HashMap<>();
        stops.forEach(stop -> {
            Proof proof = proofs.get(stop.id());
            if (proof != null) {
                own.put(stop.id(), proof);
            }
        });
        List<Incident> mine = incidents.stream().filter(incident -> incident.routeId().equals(route.id())).toList();
        return RouteSummary.of(route, stops, own, mine, breaks, receipt, now);
    }
}
