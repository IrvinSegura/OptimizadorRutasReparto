package com.irvinsegura.routeplanner.planning.infrastructure.persistence;

import com.irvinsegura.routeplanner.planning.domain.model.PlanStateException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioSolution;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Scenarios with their snapshot and plan as JSON documents: both are read and written whole, and a plan's shape
 * (routes of stops) has no use as separate rows until dispatch needs it.
 */
@Repository
class JdbcScenarioRepository implements ScenarioRepository {

    private static final String COLUMNS = """
            id, service_date, depot_id, name, status, weight_profile, time_limit_seconds, problem, solution,
            published_at, published_by, version, created_at""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    // Plans saved before a flag existed (pinned, locked) read it as false instead of failing
    private final ObjectReader problems;
    private final ObjectReader solutions;

    JdbcScenarioRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        this.problems = json.readerFor(ScenarioProblem.class)
                .without(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        this.solutions = json.readerFor(ScenarioSolution.class)
                .without(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    }

    @Override
    public void insert(PlanningScenario scenario) {
        translatingUniqueness(() -> jdbc.sql("""
                        INSERT INTO planning_scenarios (id, organization_id, service_date, depot_id, name, status,
                            weight_profile, time_limit_seconds, problem, solution, score_hard, score_medium,
                            score_soft, kpis, published_at, published_by, version, created_at, updated_at)
                        VALUES (:id, :organizationId, :serviceDate, :depotId, :name, :status, :profile, :timeLimit,
                            CAST(:problem AS jsonb), CAST(:solution AS jsonb), :hard, :medium, :soft,
                            CAST(:kpis AS jsonb), :publishedAt, :publishedBy, :version, :createdAt, :createdAt)
                        """)
                .params(parameters(scenario))
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("serviceDate", scenario.serviceDate())
                .param("depotId", scenario.depotId())
                .param("problem", json.writeValueAsString(scenario.problem()))
                .param("createdAt", Timestamp.from(scenario.createdAt()))
                .update());
    }

    @Override
    public boolean update(PlanningScenario scenario) {
        return translatingUniqueness(() -> jdbc.sql("""
                        UPDATE planning_scenarios SET name = :name, status = :status, weight_profile = :profile,
                            time_limit_seconds = :timeLimit, problem = CAST(:problem AS jsonb), solution = CAST(:solution AS jsonb), score_hard = :hard,
                            score_medium = :medium, score_soft = :soft, kpis = CAST(:kpis AS jsonb),
                            published_at = :publishedAt, published_by = :publishedBy, version = version + 1,
                            updated_at = now()
                        WHERE id = :id AND version = :version
                        """)
                .params(parameters(scenario))
                .param("problem", json.writeValueAsString(scenario.problem()))
                .update()) == 1;
    }

    @Override
    public boolean saveProgress(UUID id, ScenarioSolution solution) {
        return jdbc.sql("""
                        UPDATE planning_scenarios SET solution = CAST(:solution AS jsonb), score_hard = :hard,
                            score_medium = :medium, score_soft = :soft, kpis = CAST(:kpis AS jsonb),
                            updated_at = now()
                        WHERE id = :id AND status = 'SOLVING'
                        """)
                .params(solutionParameters(solution))
                .param("id", id)
                .update() == 1;
    }

    @Override
    public boolean finishSolving(UUID id, ScenarioSolution solution) {
        String keepOrReplace = solution == null
                ? ""
                : """
                  solution = CAST(:solution AS jsonb), score_hard = :hard, score_medium = :medium,
                  score_soft = :soft, kpis = CAST(:kpis AS jsonb),""";
        return jdbc.sql("UPDATE planning_scenarios SET " + keepOrReplace + """
                         status = 'DRAFT', version = version + 1, updated_at = now()
                        WHERE id = :id AND status = 'SOLVING'
                        """)
                .params(solution == null ? Map.of() : solutionParameters(solution))
                .param("id", id)
                .update() == 1;
    }

    @Override
    public Optional<PlanningScenario> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM planning_scenarios WHERE id = :id")
                .param("id", id)
                .query(this::map)
                .optional();
    }

    @Override
    public void lockDay(LocalDate date) {
        // Two-key advisory lock: the organization (from the session's tenant setting) and the day
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(current_setting('app.organization_id')), :day)")
                .param("day", (int) date.toEpochDay())
                .query((rs, row) -> 0)
                .list();
    }

    @Override
    public Optional<Long> versionOf(UUID id) {
        return jdbc.sql("SELECT version FROM planning_scenarios WHERE id = :id")
                .param("id", id)
                .query(Long.class)
                .optional();
    }

    @Override
    public Optional<PlanningScenario> findPublished(LocalDate date, UUID depotId) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM planning_scenarios
                        WHERE service_date = :date AND status = 'PUBLISHED' AND depot_id IS NOT DISTINCT FROM CAST(:depotId AS uuid)
                        """)
                .param("date", date)
                .param("depotId", depotId)
                .query(this::map)
                .optional();
    }

    @Override
    public List<PlanningScenario> findPublishedOn(LocalDate date) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM planning_scenarios WHERE service_date = :date AND status = 'PUBLISHED'
                        """)
                .param("date", date)
                .query(this::map)
                .list();
    }

    @Override
    public List<PlanningScenario> findByDate(LocalDate date) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM planning_scenarios WHERE service_date = :date AND status <> 'ARCHIVED'
                        ORDER BY created_at DESC, id DESC
                        """)
                .param("date", date)
                .query(this::map)
                .list();
    }

    private Map<String, Object> parameters(PlanningScenario scenario) {
        Map<String, Object> params = new HashMap<>(solutionParameters(scenario.solution()));
        params.put("id", scenario.id());
        params.put("name", scenario.name());
        params.put("status", scenario.status().name());
        params.put("profile", scenario.weightProfile().name());
        params.put("timeLimit", scenario.timeLimitSeconds());
        params.put("publishedAt", scenario.publishedAt() == null ? null : Timestamp.from(scenario.publishedAt()));
        params.put("publishedBy", scenario.publishedBy());
        params.put("version", scenario.version());
        return params;
    }

    private Map<String, Object> solutionParameters(ScenarioSolution solution) {
        Map<String, Object> params = new HashMap<>();
        params.put("solution", solution == null ? null : json.writeValueAsString(solution));
        params.put("hard", solution == null ? null : solution.hardScore());
        params.put("medium", solution == null ? null : solution.mediumScore());
        params.put("soft", solution == null ? null : solution.softScore());
        params.put("kpis", solution == null ? null : json.writeValueAsString(solution.kpis()));
        return params;
    }

    private PlanningScenario map(ResultSet row, int rowNumber) throws SQLException {
        String solution = row.getString("solution");
        Timestamp publishedAt = row.getTimestamp("published_at");
        return new PlanningScenario(
                row.getObject("id", UUID.class),
                row.getObject("service_date", LocalDate.class),
                row.getObject("depot_id", UUID.class),
                row.getString("name"),
                ScenarioStatus.valueOf(row.getString("status")),
                WeightProfile.valueOf(row.getString("weight_profile")),
                row.getInt("time_limit_seconds"),
                problems.readValue(row.getString("problem")),
                solution == null ? null : solutions.readValue(solution),
                publishedAt == null ? null : publishedAt.toInstant(),
                row.getObject("published_by", UUID.class),
                row.getInt("version"),
                row.getTimestamp("created_at").toInstant());
    }

    // The partial unique indexes guard the two rules several requests could race on
    private static int translatingUniqueness(IntSupplier statement) {
        try {
            return statement.getAsInt();
        } catch (DuplicateKeyException e) {
            String message = String.valueOf(e.getMessage());
            if (message.contains("planning_scenarios_solving_idx")) {
                throw new PlanStateException("Another scenario is being optimized; wait for it or stop it first");
            }
            if (message.contains("planning_scenarios_published_idx")) {
                throw new PlanStateException("A plan is already published for this day; withdraw it first");
            }
            throw e;
        }
    }
}
