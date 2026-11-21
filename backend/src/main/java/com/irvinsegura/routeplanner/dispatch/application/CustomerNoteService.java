package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.CustomerNotes;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The notes customers leave for the driver of their stop.
 */
@Service
class CustomerNoteService implements CustomerNotes {

    private final DispatchRepository dispatch;
    private final ApplicationEventPublisher events;

    CustomerNoteService(DispatchRepository dispatch, ApplicationEventPublisher events) {
        this.dispatch = dispatch;
        this.events = events;
    }

    @Override
    @Transactional
    public boolean addCustomerNote(UUID stopId, String note) {
        Optional<Stop> stop = dispatch.findStop(stopId);
        if (stop.isEmpty() || !dispatch.appendStopNote(stopId, note)) {
            return false;
        }
        UUID routeId = stop.get().routeId();
        dispatch.touchRoute(routeId);
        dispatch.findRoute(routeId).ifPresent(route -> events.publishEvent(new DispatchEvent.StopNoteAdded(
                TenantContext.requireOrganizationId(), routeId, route.serviceDate(), stopId, note)));
        return true;
    }
}
