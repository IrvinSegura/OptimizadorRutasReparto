package com.irvinsegura.routeplanner.sales.infrastructure.persistence;

import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Assignment;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import com.irvinsegura.routeplanner.sales.domain.port.VisitPlanRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcVisitPlanRepository implements VisitPlanRepository {

    private static final String COLUMNS = """
            location_id, customer_id, frequency, visits_per_week, allowed_days, visit_minutes, rep_id, slots
            """;

    private final JdbcClient jdbc;

    JdbcVisitPlanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<VisitPlan> all() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM visit_plans ORDER BY location_id")
                .query(JdbcVisitPlanRepository::map)
                .list();
    }

    @Override
    public Optional<VisitPlan> find(UUID locationId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM visit_plans WHERE location_id = :locationId")
                .param("locationId", locationId)
                .query(JdbcVisitPlanRepository::map)
                .optional();
    }

    @Override
    public void save(VisitPlan plan, Instant at) {
        insert(plan, at, """
                ON CONFLICT (organization_id, location_id) DO UPDATE SET
                    customer_id = excluded.customer_id, frequency = excluded.frequency,
                    visits_per_week = excluded.visits_per_week, allowed_days = excluded.allowed_days,
                    visit_minutes = excluded.visit_minutes, rep_id = excluded.rep_id, slots = excluded.slots,
                    updated_at = excluded.updated_at
                """);
    }

    @Override
    public int addMissing(Collection<VisitPlan> plans, Instant at) {
        int added = 0;
        for (VisitPlan plan : plans) {
            added += insert(plan, at, "ON CONFLICT (organization_id, location_id) DO NOTHING");
        }
        return added;
    }

    @Override
    public boolean delete(UUID locationId) {
        return jdbc.sql("DELETE FROM visit_plans WHERE location_id = :locationId")
                .param("locationId", locationId)
                .update() > 0;
    }

    @Override
    public void place(Collection<Assignment> assignments, Instant at) {
        for (Assignment assignment : assignments) {
            jdbc.sql("""
                            UPDATE visit_plans SET rep_id = :repId, slots = :slots::smallint[], updated_at = :at
                            WHERE location_id = :locationId
                            """)
                    .param("repId", assignment.repId())
                    .param("slots", SqlArrays.slots(assignment.slots()))
                    .param("at", Timestamp.from(at))
                    .param("locationId", assignment.locationId())
                    .update();
        }
    }

    private int insert(VisitPlan plan, Instant at, String onConflict) {
        return jdbc.sql("""
                        INSERT INTO visit_plans (organization_id, location_id, customer_id, frequency,
                            visits_per_week, allowed_days, visit_minutes, rep_id, slots, created_at, updated_at)
                        VALUES (:organizationId, :locationId, :customerId, :frequency, :visitsPerWeek,
                            :allowedDays::smallint[], :visitMinutes, :repId, :slots::smallint[], :at, :at)
                        """ + onConflict)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("locationId", plan.locationId())
                .param("customerId", plan.customerId())
                .param("frequency", plan.frequency().name())
                .param("visitsPerWeek", plan.visitsPerWeek())
                .param("allowedDays", SqlArrays.days(plan.allowedDays()))
                .param("visitMinutes", plan.visitMinutes())
                .param("repId", plan.repId())
                .param("slots", SqlArrays.slots(plan.slots()))
                .param("at", Timestamp.from(at))
                .update();
    }

    private static VisitPlan map(ResultSet rs, int row) throws SQLException {
        return new VisitPlan(rs.getObject("location_id", UUID.class), rs.getObject("customer_id", UUID.class),
                VisitFrequency.valueOf(rs.getString("frequency")), rs.getInt("visits_per_week"),
                SqlArrays.days(rs.getArray("allowed_days")), rs.getInt("visit_minutes"),
                rs.getObject("rep_id", UUID.class), SqlArrays.slots(rs.getArray("slots")));
    }
}
