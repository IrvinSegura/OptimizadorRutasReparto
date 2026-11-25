package com.irvinsegura.routeplanner.sales.infrastructure.persistence;

import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Assignment;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Status;
import com.irvinsegura.routeplanner.sales.domain.port.TerritoryPlanRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTerritoryPlanRepository implements TerritoryPlanRepository {

    private static final String COLUMNS = """
            id, status, max_visits_per_day, time_limit_seconds, hard_score, soft_score, error, created_by,
            created_at, solved_at, applied_at
            """;

    private final JdbcClient jdbc;

    JdbcTerritoryPlanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void create(TerritoryPlan plan) {
        jdbc.sql("""
                        INSERT INTO territory_plans (id, organization_id, status, max_visits_per_day,
                            time_limit_seconds, created_by, created_at)
                        VALUES (:id, :organizationId, :status, :maxVisitsPerDay, :timeLimitSeconds, :createdBy,
                            :createdAt)
                        """)
                .param("id", plan.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("status", plan.status().name())
                .param("maxVisitsPerDay", plan.maxVisitsPerDay())
                .param("timeLimitSeconds", plan.timeLimitSeconds())
                .param("createdBy", plan.createdBy())
                .param("createdAt", Timestamp.from(plan.createdAt()))
                .update();
    }

    @Override
    public Optional<TerritoryPlan> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM territory_plans WHERE id = :id")
                .param("id", id)
                .query(JdbcTerritoryPlanRepository::map)
                .optional();
    }

    @Override
    public List<TerritoryPlan> recent(int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM territory_plans ORDER BY created_at DESC LIMIT :limit")
                .param("limit", limit)
                .query(JdbcTerritoryPlanRepository::map)
                .list();
    }

    @Override
    public boolean anySolving() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM territory_plans WHERE status = 'SOLVING')")
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<Assignment> assignments(UUID planId) {
        return jdbc.sql("""
                        SELECT location_id, rep_id, slots FROM territory_assignments WHERE plan_id = :planId
                        """)
                .param("planId", planId)
                .query((rs, row) -> new Assignment(rs.getObject("location_id", UUID.class),
                        rs.getObject("rep_id", UUID.class), SqlArrays.slots(rs.getArray("slots"))))
                .list();
    }

    @Override
    public void solved(UUID id, long hardScore, long softScore, List<Assignment> assignments, Instant at) {
        UUID organizationId = TenantContext.requireOrganizationId();
        for (Assignment assignment : assignments) {
            jdbc.sql("""
                            INSERT INTO territory_assignments (organization_id, plan_id, location_id, rep_id, slots)
                            VALUES (:organizationId, :planId, :locationId, :repId, :slots::smallint[])
                            """)
                    .param("organizationId", organizationId)
                    .param("planId", id)
                    .param("locationId", assignment.locationId())
                    .param("repId", assignment.repId())
                    .param("slots", SqlArrays.slots(assignment.slots()))
                    .update();
        }
        jdbc.sql("""
                        UPDATE territory_plans SET status = 'SOLVED', hard_score = :hard, soft_score = :soft,
                            solved_at = :at
                        WHERE id = :id
                        """)
                .param("hard", hardScore)
                .param("soft", softScore)
                .param("at", Timestamp.from(at))
                .param("id", id)
                .update();
    }

    @Override
    public void failed(UUID id, String error, Instant at) {
        jdbc.sql("UPDATE territory_plans SET status = 'FAILED', error = :error, solved_at = :at WHERE id = :id")
                .param("error", error)
                .param("at", Timestamp.from(at))
                .param("id", id)
                .update();
    }

    @Override
    public void applied(UUID id, Instant at) {
        jdbc.sql("UPDATE territory_plans SET status = 'APPLIED', applied_at = :at WHERE id = :id")
                .param("at", Timestamp.from(at))
                .param("id", id)
                .update();
    }

    private static TerritoryPlan map(ResultSet rs, int row) throws SQLException {
        return new TerritoryPlan(rs.getObject("id", UUID.class), Status.valueOf(rs.getString("status")),
                rs.getInt("max_visits_per_day"), rs.getInt("time_limit_seconds"),
                rs.getObject("hard_score", Long.class), rs.getObject("soft_score", Long.class),
                rs.getString("error"), rs.getObject("created_by", UUID.class), instant(rs, "created_at"),
                instant(rs, "solved_at"), instant(rs, "applied_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
