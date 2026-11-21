package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.planning.ExecutionSnapshotProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What planning needs to know about routes already executing before it replans a day.
 */
@Service
class ExecutionSnapshotService implements ExecutionSnapshotProvider {

    private final DispatchRepository dispatch;

    ExecutionSnapshotService(DispatchRepository dispatch) {
        this.dispatch = dispatch;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasStartedRoutes(UUID scenarioId) {
        return dispatch.routesOfScenario(scenarioId).stream().anyMatch(route -> route.status() != RouteStatus.ASSIGNED);
    }

    @Override
    @Transactional
    public boolean lockStartedRoutes(UUID scenarioId) {
        return dispatch.routesOfScenarioForUpdate(scenarioId).stream()
                .anyMatch(route -> route.status() != RouteStatus.ASSIGNED);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> vehiclesOnTheStreet(LocalDate date) {
        return dispatch.routesOn(date).stream()
                .filter(route -> route.status() != RouteStatus.ASSIGNED)
                .map(Route::vehicleId)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> orderIdsOnRoutes(UUID scenarioId) {
        List<UUID> routeIds = dispatch.routesOfScenario(scenarioId).stream().map(Route::id).toList();
        return dispatch.stopsOf(routeIds).values().stream()
                .flatMap(List::stream)
                .filter(stop -> stop.status() != StopStatus.CANCELLED)
                .flatMap(stop -> stop.orderIds().stream())
                .toList();
    }
}
