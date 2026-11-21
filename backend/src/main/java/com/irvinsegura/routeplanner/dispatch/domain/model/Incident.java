package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record Incident(
        UUID id,
        UUID routeId,
        UUID stopId,
        IncidentKind kind,
        String description,
        List<UUID> photoFileIds,
        GeoPoint point,
        IncidentStatus status,
        Instant reportedAt,
        UUID resolvedBy,
        Instant resolvedAt,
        String resolution) {

    public Incident {
        photoFileIds = photoFileIds == null ? List.of() : List.copyOf(photoFileIds);
        description = Texts.limited(description, 1000);
        if (kind == null) {
            throw new InvalidDispatchException("Say what kind of incident it is");
        }
    }

    public Incident resolved(UUID by, String notes, Instant at) {
        if (status == IncidentStatus.RESOLVED) {
            throw new DispatchStateException("INCIDENT_STATE", "The incident is already resolved");
        }
        return new Incident(id, routeId, stopId, kind, description, photoFileIds, point, IncidentStatus.RESOLVED,
                reportedAt, by, at, Texts.limited(notes, 500));
    }
}
