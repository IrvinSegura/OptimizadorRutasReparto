package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.DriverIncident;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentInboxItem;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentMessageView;
import com.irvinsegura.routeplanner.dispatch.application.DispatchViews.IncidentView;
import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.MessageAuthor;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteNotFoundException;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository.InboxIncident;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The conversation between the office and the driver about each incident. The office sees every thread; a driver only
 * those of incidents on their own routes.
 */
@Service
public class IncidentThreadService {

    private final DispatchRepository dispatch;
    private final IncidentRepository incidentRepository;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    IncidentThreadService(DispatchRepository dispatch, IncidentRepository incidentRepository,
            Organizations organizations, ApplicationEventPublisher events, Clock clock) {
        this.dispatch = dispatch;
        this.incidentRepository = incidentRepository;
        this.organizations = organizations;
        this.events = events;
        this.clock = clock;
    }

    /** What the office reads: the incident and its messages, oldest first. */
    public record IncidentThread(IncidentView incident, List<IncidentMessageView> messages) {
    }

    // ---- Office

    @Transactional(readOnly = true)
    public IncidentThread thread(UUID incidentId) {
        Incident incident = incidentRepository.findIncident(incidentId).orElseThrow(IncidentNotFoundException::new);
        return thread(incident);
    }

    /**
     * @param messageId the client's id for the message, so sending it again does not repeat it
     */
    @Transactional
    public IncidentThread postFromOffice(UUID incidentId, UUID operatorId, UUID messageId, String body) {
        Incident incident = incidentRepository.findIncident(incidentId).orElseThrow(IncidentNotFoundException::new);
        post(incident, MessageAuthor.OFFICE, operatorId, messageId, body);
        return thread(incident);
    }

    /** How many days the inbox lists at once. */
    public static final int MAX_INBOX_DAYS = 31;

    /**
     * The conversations about the incidents of those days' routes, the most recently moved first.
     */
    @Transactional(readOnly = true)
    public List<IncidentInboxItem> between(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_INBOX_DAYS);
        List<InboxIncident> rows = incidentRepository.incidentsBetween(range.from(), range.to());
        Map<UUID, ThreadStatus> threads = incidentRepository.threadsOf(
                rows.stream().map(row -> row.incident().id()).toList());
        return rows.stream()
                .map(row -> IncidentInboxItem.of(row, threads.getOrDefault(row.incident().id(), ThreadStatus.EMPTY)))
                .sorted(Comparator.comparing(IncidentInboxItem::lastAt).reversed())
                .toList();
    }

    // ---- Driver

    /**
     * The incidents the driver reported today, newest first, each with its whole thread so the phone can show it.
     */
    @Transactional(readOnly = true)
    public List<DriverIncident> today(UUID driverId) {
        LocalDate today = LocalDate.now(clock.withZone(
                organizations.operatingSettings(TenantContext.requireOrganizationId()).timeZone()));
        List<Route> routes = dispatch.routesOfDriver(driverId, today);
        List<Incident> incidents = incidentRepository.incidentsOf(routes.stream().map(Route::id).toList()).stream()
                .sorted(Comparator.comparing(Incident::reportedAt).reversed())
                .toList();
        Map<UUID, ThreadStatus> threads = incidentRepository.threadsOf(incidents.stream().map(Incident::id).toList());
        Map<UUID, String> customers = dispatch.stopsOf(routes.stream().map(Route::id).toList()).values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toMap(Stop::id, Stop::customerName, (a, b) -> a));
        return incidents.stream()
                .map(incident -> new DriverIncident(
                        IncidentView.of(incident, threads.getOrDefault(incident.id(), ThreadStatus.EMPTY)),
                        incident.stopId() == null ? null : customers.get(incident.stopId()),
                        messagesOf(incident.id())))
                .toList();
    }

    /**
     * Only on an incident of one of the driver's routes; any other looks as if it did not exist.
     */
    @Transactional
    public DriverIncident postFromDriver(UUID driverId, UUID incidentId, UUID messageId, String body) {
        Incident incident = incidentRepository.findIncident(incidentId).orElseThrow(IncidentNotFoundException::new);
        Route route = dispatch.findRoute(incident.routeId()).orElseThrow(IncidentNotFoundException::new);
        if (!driverId.equals(route.driverId())) {
            throw new IncidentNotFoundException();
        }
        post(incident, MessageAuthor.DRIVER, driverId, messageId, body);
        String customer = incident.stopId() == null ? null
                : dispatch.findStop(incident.stopId()).map(Stop::customerName).orElse(null);
        IncidentThread thread = thread(incident);
        return new DriverIncident(thread.incident(), customer, thread.messages());
    }

    // ----

    private void post(Incident incident, MessageAuthor author, UUID authorId, UUID messageId, String body) {
        IncidentMessage message = new IncidentMessage(messageId, incident.id(), author, authorId, body,
                clock.instant());
        if (!incidentRepository.insertIncidentMessage(message)) {
            return;
        }
        Route route = dispatch.findRoute(incident.routeId()).orElseThrow(RouteNotFoundException::new);
        dispatch.touchRoute(route.id());
        events.publishEvent(new DispatchEvent.IncidentMessagePosted(TenantContext.requireOrganizationId(),
                route.id(), route.serviceDate(), incident.id(), author == MessageAuthor.OFFICE, message.body()));
    }

    private IncidentThread thread(Incident incident) {
        ThreadStatus status = incidentRepository.threadsOf(List.of(incident.id()))
                .getOrDefault(incident.id(), ThreadStatus.EMPTY);
        return new IncidentThread(IncidentView.of(incident, status), messagesOf(incident.id()));
    }

    private List<IncidentMessageView> messagesOf(UUID incidentId) {
        return incidentRepository.messagesOf(incidentId).stream().map(IncidentMessageView::of).toList();
    }
}
