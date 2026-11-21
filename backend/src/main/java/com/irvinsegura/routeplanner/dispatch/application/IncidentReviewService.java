package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentView;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The incidents drivers report, as the office lists and resolves them.
 */
@Service
public class IncidentReviewService {

    private final IncidentRepository incidentRepository;
    private final DispatchRepository dispatch;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    IncidentReviewService(IncidentRepository incidentRepository, DispatchRepository dispatch,
            ApplicationEventPublisher events, Clock clock) {
        this.incidentRepository = incidentRepository;
        this.dispatch = dispatch;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param status null for every status
     */
    @Transactional(readOnly = true)
    public List<IncidentView> incidents(LocalDate date, IncidentStatus status) {
        return views(incidentRepository.incidentsOn(date, status));
    }

    @Transactional
    public IncidentView resolveIncident(UUID id, UUID resolvedBy, String notes) {
        Incident incident = incidentRepository.findIncident(id).orElseThrow(IncidentNotFoundException::new);
        Incident resolved = incident.resolved(resolvedBy, notes, clock.instant());
        incidentRepository.updateIncident(resolved);
        Route route = dispatch.findRoute(incident.routeId()).orElseThrow(RouteNotFoundException::new);
        dispatch.touchRoute(route.id());
        events.publishEvent(new DispatchEvent.IncidentResolved(TenantContext.requireOrganizationId(), route.id(),
                route.serviceDate(), id));
        return views(List.of(resolved)).getFirst();
    }

    /**
     * The incidents with the state of their conversation with the office.
     */
    List<IncidentView> views(List<Incident> incidents) {
        Map<UUID, ThreadStatus> threads = incidentRepository.threadsOf(incidents.stream().map(Incident::id).toList());
        return incidents.stream()
                .map(incident -> IncidentView.of(incident, threads.getOrDefault(incident.id(), ThreadStatus.EMPTY)))
                .toList();
    }
}
