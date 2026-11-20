-- Planning scenarios: a day's attempt at a plan. The orders and vehicles are kept as a snapshot taken when the
-- scenario was created (problem), so later edits to the catalogs do not change a plan under the dispatcher's feet, and
-- the best plan found is kept as it improves (solution), so a crash mid-optimization loses at most a few seconds. The
-- depot belongs to the fleet module, so it is not a foreign key here.
CREATE TABLE planning_scenarios (
    id                 UUID        PRIMARY KEY,
    organization_id    UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    service_date       DATE        NOT NULL,
    depot_id           UUID,
    name               TEXT        NOT NULL,
    status             TEXT        NOT NULL,
    weight_profile     TEXT        NOT NULL,
    time_limit_seconds INT         NOT NULL,
    problem            JSONB       NOT NULL,
    solution           JSONB,
    score_hard         BIGINT,
    score_medium       BIGINT,
    score_soft         BIGINT,
    kpis               JSONB,
    published_at       TIMESTAMPTZ,
    published_by       UUID,
    version            INT         NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    CONSTRAINT planning_scenarios_name_check CHECK (length(name) BETWEEN 1 AND 80),
    CONSTRAINT planning_scenarios_status_check CHECK (status IN ('DRAFT', 'SOLVING', 'PUBLISHED', 'ARCHIVED')),
    CONSTRAINT planning_scenarios_profile_check CHECK (
        weight_profile IN ('BALANCED', 'FEWER_VEHICLES', 'FEWER_KILOMETERS', 'STRICT_PUNCTUALITY')),
    CONSTRAINT planning_scenarios_time_limit_check CHECK (time_limit_seconds BETWEEN 5 AND 600),
    -- Only a plan that breaks no hard rule is published
    CONSTRAINT planning_scenarios_published_check CHECK (
        status <> 'PUBLISHED' OR (solution IS NOT NULL AND score_hard = 0 AND published_at IS NOT NULL))
);

CREATE INDEX planning_scenarios_day_idx ON planning_scenarios (organization_id, service_date DESC, created_at DESC);

-- One published plan per day and depot (a plan for every depot counts as its own)
CREATE UNIQUE INDEX planning_scenarios_published_idx ON planning_scenarios (
    organization_id, service_date, COALESCE(depot_id, '00000000-0000-0000-0000-000000000000'))
    WHERE status = 'PUBLISHED';

-- One optimization per organization at a time, so a single organization cannot take every solver thread
CREATE UNIQUE INDEX planning_scenarios_solving_idx ON planning_scenarios (organization_id) WHERE status = 'SOLVING';

ALTER TABLE planning_scenarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE planning_scenarios FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON planning_scenarios
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
