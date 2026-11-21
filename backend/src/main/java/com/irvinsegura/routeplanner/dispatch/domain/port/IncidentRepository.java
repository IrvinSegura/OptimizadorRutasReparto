package com.irvinsegura.routeplanner.dispatch.domain.port;

import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's incidents and the messages about each one.
 */
public interface IncidentRepository {

    /**
     * @return false if an incident with that id exists already
     */
    boolean insertIncident(Incident incident);

    void updateIncident(Incident incident);

    Optional<Incident> findIncident(UUID id);

    List<Incident> incidentsOf(Collection<UUID> routeIds);

    List<Incident> incidentsOn(LocalDate date, IncidentStatus status);

    /**
     * An incident with the route and customer it happened on, for the office's inbox.
     *
     * @param customerName null when the incident is not about a stop
     */
    record InboxIncident(Incident incident, LocalDate serviceDate, String vehicleName, String driverName,
            String customerName) {
    }

    /** The incidents of the routes of those days, both included. */
    List<InboxIncident> incidentsBetween(LocalDate from, LocalDate to);

    /**
     * @return false if a message with that id exists already
     */
    boolean insertIncidentMessage(IncidentMessage message);

    /** Oldest first. */
    List<IncidentMessage> messagesOf(UUID incidentId);

    /** Incidents without messages are left out. */
    Map<UUID, ThreadStatus> threadsOf(Collection<UUID> incidentIds);
}
