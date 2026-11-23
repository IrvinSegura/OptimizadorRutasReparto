package com.irvinsegura.routeplanner.geo.infrastructure.persistence;

import com.irvinsegura.routeplanner.geo.TrafficProfile.DayKind;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import com.irvinsegura.routeplanner.geo.TrafficProfiles.TrafficState;
import com.irvinsegura.routeplanner.geo.domain.port.TrafficStore;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTrafficStore implements TrafficStore {

    private final JdbcClient jdbc;

    JdbcTrafficStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public TrafficState state() {
        List<Factor> factors = jdbc.sql("""
                        SELECT day_kind, band_start, factor, samples FROM traffic_factors
                        ORDER BY day_kind, band_start
                        """)
                .query((rs, row) -> new Factor(DayKind.valueOf(rs.getString("day_kind")), rs.getInt("band_start"),
                        rs.getDouble("factor"), rs.getInt("samples")))
                .list();
        return jdbc.sql("SELECT enabled, learned_at, changed_at FROM traffic_settings")
                .query((rs, row) -> new TrafficState(rs.getBoolean("enabled"), instant(rs.getTimestamp("learned_at")),
                        instant(rs.getTimestamp("changed_at")), factors))
                .optional()
                .orElse(new TrafficState(false, null, null, factors));
    }

    @Override
    public void replaceFactors(List<Factor> factors, Instant learnedAt) {
        UUID organizationId = TenantContext.requireOrganizationId();
        jdbc.sql("DELETE FROM traffic_factors").update();
        for (Factor factor : factors) {
            jdbc.sql("""
                            INSERT INTO traffic_factors (organization_id, day_kind, band_start, factor, samples)
                            VALUES (:organizationId, :dayKind, :bandStart, :factor, :samples)
                            """)
                    .param("organizationId", organizationId)
                    .param("dayKind", factor.dayKind().name())
                    .param("bandStart", factor.bandStartHour())
                    .param("factor", factor.factor())
                    .param("samples", factor.samples())
                    .update();
        }
        jdbc.sql("""
                        INSERT INTO traffic_settings (organization_id, enabled, learned_at)
                        VALUES (:organizationId, false, :learnedAt)
                        ON CONFLICT (organization_id) DO UPDATE SET learned_at = excluded.learned_at
                        """)
                .param("organizationId", organizationId)
                .param("learnedAt", Timestamp.from(learnedAt))
                .update();
    }

    @Override
    public void setEnabled(boolean enabled, UUID changedBy, Instant changedAt) {
        jdbc.sql("""
                        INSERT INTO traffic_settings (organization_id, enabled, changed_at, changed_by)
                        VALUES (:organizationId, :enabled, :changedAt, :changedBy)
                        ON CONFLICT (organization_id) DO UPDATE SET enabled = excluded.enabled,
                            changed_at = excluded.changed_at, changed_by = excluded.changed_by
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("enabled", enabled)
                .param("changedAt", Timestamp.from(changedAt))
                .param("changedBy", changedBy)
                .update();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
