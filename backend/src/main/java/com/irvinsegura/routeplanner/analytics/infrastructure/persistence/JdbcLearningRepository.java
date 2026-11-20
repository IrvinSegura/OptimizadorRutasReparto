package com.irvinsegura.routeplanner.analytics.infrastructure.persistence;

import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations.Proofs;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Learned;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.analytics.domain.port.LearningRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLearningRepository implements LearningRepository {

    private static final String SERVICE_TIME = "SERVICE_TIME";
    private static final String LOCATION = "LOCATION";
    private static final String DEMAND = "DEMAND";

    private final JdbcClient jdbc;

    JdbcLearningRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> dismissedDemand(LocalDate date) {
        return Set.copyOf(jdbc.sql("""
                        SELECT subject_id FROM dismissed_suggestions WHERE kind = :kind AND suggested_value = :day
                        """)
                .param("kind", DEMAND)
                .param("day", date.toEpochDay())
                .query(UUID.class)
                .list());
    }

    @Override
    public void dismissDemand(UUID locationId, LocalDate date, UUID dismissedBy, Instant at) {
        jdbc.sql("""
                        INSERT INTO dismissed_suggestions (organization_id, kind, subject_id, suggested_value,
                            dismissed_by, dismissed_at)
                        VALUES (:organizationId, :kind, :subjectId, :value, :by, :at)
                        ON CONFLICT (organization_id, kind, subject_id) DO UPDATE SET
                            suggested_value = excluded.suggested_value, dismissed_by = excluded.dismissed_by,
                            dismissed_at = excluded.dismissed_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("kind", DEMAND)
                .param("subjectId", locationId)
                .param("value", date.toEpochDay())
                .param("by", dismissedBy)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public List<Learned> serviceTimes(int recent, int minVisits, int shortestSeconds, int longestSeconds) {
        // A delivery recorded away from the place says nothing about how long the place takes
        return jdbc.sql("""
                        WITH visits AS (
                            SELECT location_id, customer_code, customer_name, service_date,
                                   actual_service_seconds AS seconds,
                                   row_number() OVER (PARTITION BY location_id ORDER BY completed_at DESC) AS n
                            FROM stop_facts
                            WHERE status IN ('DELIVERED', 'PARTIALLY_DELIVERED')
                              AND actual_service_seconds BETWEEN :shortest AND :longest
                              AND outside_geofence IS NOT TRUE
                              AND completed_at IS NOT NULL
                        )
                        SELECT location_id,
                               (array_agg(customer_code ORDER BY n))[1] AS customer_code,
                               (array_agg(customer_name ORDER BY n))[1] AS customer_name,
                               count(*) AS visits,
                               percentile_cont(0.5) WITHIN GROUP (ORDER BY seconds) AS median,
                               percentile_cont(0.25) WITHIN GROUP (ORDER BY seconds) AS low,
                               percentile_cont(0.75) WITHIN GROUP (ORDER BY seconds) AS high,
                               max(service_date) AS last_visit
                        FROM visits
                        WHERE n <= :recent
                        GROUP BY location_id
                        HAVING count(*) >= :minVisits
                        """)
                .param("recent", recent)
                .param("minVisits", minVisits)
                .param("shortest", shortestSeconds)
                .param("longest", longestSeconds)
                .query((rs, row) -> new Learned(rs.getObject("location_id", UUID.class), rs.getString("customer_code"),
                        rs.getString("customer_name"), rs.getInt("visits"), rs.getDouble("median"),
                        rs.getDouble("low"), rs.getDouble("high"), rs.getObject("last_visit", java.time.LocalDate.class)))
                .list();
    }

    @Override
    public Map<UUID, Integer> dismissedServiceTimes() {
        Map<UUID, Integer> dismissed = new HashMap<>();
        jdbc.sql("SELECT subject_id, suggested_value FROM dismissed_suggestions WHERE kind = :kind")
                .param("kind", SERVICE_TIME)
                .query(rs -> {
                    dismissed.put(rs.getObject("subject_id", UUID.class), rs.getInt("suggested_value"));
                });
        return dismissed;
    }

    @Override
    public void dismissServiceTime(UUID locationId, int suggestedSeconds, UUID dismissedBy, Instant at) {
        jdbc.sql("""
                        INSERT INTO dismissed_suggestions (organization_id, kind, subject_id, suggested_value,
                            dismissed_by, dismissed_at)
                        VALUES (:organizationId, :kind, :subjectId, :value, :by, :at)
                        ON CONFLICT (organization_id, kind, subject_id) DO UPDATE SET
                            suggested_value = excluded.suggested_value, dismissed_by = excluded.dismissed_by,
                            dismissed_at = excluded.dismissed_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("kind", SERVICE_TIME)
                .param("subjectId", locationId)
                .param("value", suggestedSeconds)
                .param("by", dismissedBy)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public List<Proofs> proofPoints(int recent, int minProofs) {
        record Row(UUID locationId, GeoPoint point, LocalDate serviceDate) {
        }
        List<Row> rows = jdbc.sql("""
                        WITH proofs AS (
                            SELECT location_id, service_date, ST_Y(proof_point::geometry) AS lat,
                                   ST_X(proof_point::geometry) AS lon,
                                   row_number() OVER (PARTITION BY location_id ORDER BY completed_at DESC) AS n,
                                   count(*) OVER (PARTITION BY location_id) AS total
                            FROM stop_facts
                            WHERE status IN ('DELIVERED', 'PARTIALLY_DELIVERED')
                              AND proof_point IS NOT NULL
                              AND completed_at IS NOT NULL
                        )
                        SELECT location_id, service_date, lat, lon
                        FROM proofs
                        WHERE n <= :recent AND total >= :minProofs
                        ORDER BY location_id, n
                        """)
                .param("recent", recent)
                .param("minProofs", minProofs)
                .query((rs, row) -> new Row(rs.getObject("location_id", UUID.class),
                        new GeoPoint(rs.getDouble("lat"), rs.getDouble("lon")),
                        rs.getObject("service_date", LocalDate.class)))
                .list();
        Map<UUID, List<Row>> byPlace = new LinkedHashMap<>();
        rows.forEach(row -> byPlace.computeIfAbsent(row.locationId(), id -> new ArrayList<>()).add(row));
        return byPlace.entrySet().stream()
                .map(entry -> new Proofs(entry.getKey(), entry.getValue().stream().map(Row::point).toList(),
                        entry.getValue().getFirst().serviceDate()))
                .toList();
    }

    @Override
    public Map<UUID, GeoPoint> dismissedLocations() {
        Map<UUID, GeoPoint> dismissed = new HashMap<>();
        jdbc.sql("""
                        SELECT subject_id, suggested_latitude, suggested_longitude FROM dismissed_suggestions
                        WHERE kind = :kind AND suggested_latitude IS NOT NULL
                        """)
                .param("kind", LOCATION)
                .query(rs -> {
                    dismissed.put(rs.getObject("subject_id", UUID.class),
                            new GeoPoint(rs.getDouble("suggested_latitude"), rs.getDouble("suggested_longitude")));
                });
        return dismissed;
    }

    @Override
    public void dismissLocation(UUID locationId, GeoPoint suggested, int distanceMeters, UUID dismissedBy,
            Instant at) {
        // suggested_value keeps how far the point would have moved, in meters
        jdbc.sql("""
                        INSERT INTO dismissed_suggestions (organization_id, kind, subject_id, suggested_value,
                            suggested_latitude, suggested_longitude, dismissed_by, dismissed_at)
                        VALUES (:organizationId, :kind, :subjectId, :value, :lat, :lon, :by, :at)
                        ON CONFLICT (organization_id, kind, subject_id) DO UPDATE SET
                            suggested_value = excluded.suggested_value,
                            suggested_latitude = excluded.suggested_latitude,
                            suggested_longitude = excluded.suggested_longitude,
                            dismissed_by = excluded.dismissed_by, dismissed_at = excluded.dismissed_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("kind", LOCATION)
                .param("subjectId", locationId)
                .param("value", distanceMeters)
                .param("lat", suggested.latitude())
                .param("lon", suggested.longitude())
                .param("by", dismissedBy)
                .param("at", Timestamp.from(at))
                .update();
    }
}
