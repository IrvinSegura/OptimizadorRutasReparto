package com.irvinsegura.routeplanner.analytics.infrastructure.persistence;

import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import com.irvinsegura.routeplanner.analytics.domain.port.LegObservationRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLegObservationRepository implements LegObservationRepository {

    private final JdbcClient jdbc;

    JdbcLegObservationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replaceRoute(UUID routeId, List<LegObservation> legs) {
        jdbc.sql("DELETE FROM leg_observations WHERE route_id = :routeId").param("routeId", routeId).update();
        UUID organizationId = TenantContext.requireOrganizationId();
        for (LegObservation leg : legs) {
            // A stop moved to another route mid-day keeps a single leg: the one it was reached by
            jdbc.sql("""
                            INSERT INTO leg_observations (stop_id, organization_id, route_id, service_date,
                                departed_at, arrived_at, estimated_seconds, actual_seconds, service_seconds)
                            VALUES (:stopId, :organizationId, :routeId, :serviceDate, :departedAt, :arrivedAt,
                                :estimated, :actual, :service)
                            ON CONFLICT (stop_id) DO UPDATE SET route_id = excluded.route_id,
                                service_date = excluded.service_date, departed_at = excluded.departed_at,
                                arrived_at = excluded.arrived_at, estimated_seconds = excluded.estimated_seconds,
                                actual_seconds = excluded.actual_seconds, service_seconds = excluded.service_seconds
                            """)
                    .param("stopId", leg.stopId())
                    .param("organizationId", organizationId)
                    .param("routeId", leg.routeId())
                    .param("serviceDate", leg.serviceDate())
                    .param("departedAt", Timestamp.from(leg.departedAt()))
                    .param("arrivedAt", Timestamp.from(leg.arrivedAt()))
                    .param("estimated", leg.estimatedSeconds())
                    .param("actual", leg.actualSeconds())
                    .param("service", leg.serviceSeconds())
                    .update();
        }
    }

    @Override
    public List<LegObservation> between(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT stop_id, route_id, service_date, departed_at, arrived_at, estimated_seconds,
                            actual_seconds, service_seconds
                        FROM leg_observations WHERE service_date BETWEEN :from AND :to
                        ORDER BY route_id, arrived_at
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new LegObservation(rs.getObject("stop_id", UUID.class),
                        rs.getObject("route_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                        rs.getTimestamp("departed_at").toInstant(), rs.getTimestamp("arrived_at").toInstant(),
                        rs.getInt("estimated_seconds"), rs.getInt("actual_seconds"), rs.getInt("service_seconds")))
                .list();
    }
}
