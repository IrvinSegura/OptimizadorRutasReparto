-- Pre-sales: how often each store's location is visited to take its order, the territory plans that give each one a
-- sales rep and its days over a four-week cycle, the reps' day routes and what each visit ended in. Locations, reps
-- and orders belong to other modules, so they are kept by id without foreign keys.

-- allowed_days holds ISO weekdays (1 Monday .. 7 Sunday); slots the days of the cycle, 0 to 27, one per visit
CREATE TABLE visit_plans (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    location_id     UUID        NOT NULL,
    customer_id     UUID        NOT NULL,
    frequency       TEXT        NOT NULL,
    visits_per_week SMALLINT    NOT NULL,
    allowed_days    SMALLINT[]  NOT NULL,
    visit_minutes   SMALLINT    NOT NULL,
    rep_id          UUID,
    slots           SMALLINT[]  NOT NULL DEFAULT '{}',
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, location_id),
    CONSTRAINT visit_plans_frequency_check CHECK (frequency IN ('WEEKLY', 'FORTNIGHTLY', 'FOUR_WEEKLY')),
    CONSTRAINT visit_plans_visits_check CHECK (visits_per_week BETWEEN 1 AND 6
        AND (frequency = 'WEEKLY' OR visits_per_week = 1)),
    CONSTRAINT visit_plans_days_check CHECK (cardinality(allowed_days) BETWEEN 1 AND 7
        AND 1 <= ALL (allowed_days) AND 7 >= ALL (allowed_days)),
    CONSTRAINT visit_plans_minutes_check CHECK (visit_minutes BETWEEN 1 AND 120),
    CONSTRAINT visit_plans_slots_check CHECK (0 <= ALL (slots) AND 27 >= ALL (slots)
        AND (rep_id IS NOT NULL OR cardinality(slots) = 0))
);

CREATE INDEX visit_plans_rep_idx ON visit_plans (organization_id, rep_id) WHERE rep_id IS NOT NULL;

-- A territory solved in the background; once applied, its assignments are copied to visit_plans
CREATE TABLE territory_plans (
    id                 UUID        PRIMARY KEY,
    organization_id    UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    status             TEXT        NOT NULL,
    max_visits_per_day SMALLINT    NOT NULL,
    time_limit_seconds SMALLINT    NOT NULL,
    hard_score         BIGINT,
    soft_score         BIGINT,
    error              TEXT,
    created_by         UUID        NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    solved_at          TIMESTAMPTZ,
    applied_at         TIMESTAMPTZ,
    CONSTRAINT territory_plans_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT territory_plans_status_check CHECK (status IN ('SOLVING', 'SOLVED', 'APPLIED', 'FAILED')),
    CONSTRAINT territory_plans_limits_check CHECK (max_visits_per_day BETWEEN 1 AND 200
        AND time_limit_seconds BETWEEN 5 AND 600)
);

CREATE INDEX territory_plans_created_idx ON territory_plans (organization_id, created_at DESC);

CREATE TABLE territory_assignments (
    organization_id UUID       NOT NULL,
    plan_id         UUID       NOT NULL,
    location_id     UUID       NOT NULL,
    rep_id          UUID       NOT NULL,
    slots           SMALLINT[] NOT NULL,
    PRIMARY KEY (organization_id, plan_id, location_id),
    CONSTRAINT territory_assignments_plan_fkey FOREIGN KEY (organization_id, plan_id)
        REFERENCES territory_plans (organization_id, id) ON DELETE CASCADE
);

-- One route per rep and day, built from the visit plans due that day
CREATE TABLE sales_routes (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    visit_date      DATE        NOT NULL,
    rep_id          UUID        NOT NULL,
    leaves_at       TIME,
    returns_at      TIME,
    distance_meters BIGINT      NOT NULL DEFAULT 0,
    built_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT sales_routes_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT sales_routes_day_key UNIQUE (organization_id, visit_date, rep_id)
);

-- sequence is null for a visit that did not fit the rep's day; order_id and order_ref are the order the visit took,
-- if any, and its reference in the orders module
CREATE TABLE sales_visits (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL,
    route_id        UUID        NOT NULL,
    location_id     UUID        NOT NULL,
    customer_id     UUID        NOT NULL,
    sequence        SMALLINT,
    arrives_at      TIME,
    departs_at      TIME,
    status          TEXT        NOT NULL DEFAULT 'PENDING',
    no_order_reason TEXT,
    order_id        UUID,
    order_ref       TEXT,
    delivery_date   DATE,
    recorded_at     TIMESTAMPTZ,
    CONSTRAINT sales_visits_route_fkey FOREIGN KEY (organization_id, route_id)
        REFERENCES sales_routes (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT sales_visits_place_key UNIQUE (route_id, location_id),
    CONSTRAINT sales_visits_status_check CHECK (status IN ('PENDING', 'ORDERED', 'NO_ORDER')),
    CONSTRAINT sales_visits_reason_check CHECK (no_order_reason IS NULL OR length(no_order_reason) <= 200)
);

-- What the rep app already sent, so a batch retried after losing signal is not applied twice
CREATE TABLE sales_actions (
    organization_id UUID        NOT NULL,
    action_id       UUID        NOT NULL,
    rep_id          UUID        NOT NULL,
    received_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, action_id)
);

ALTER TABLE visit_plans ENABLE ROW LEVEL SECURITY;
ALTER TABLE visit_plans FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON visit_plans
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE territory_plans ENABLE ROW LEVEL SECURITY;
ALTER TABLE territory_plans FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON territory_plans
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE territory_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE territory_assignments FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON territory_assignments
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE sales_routes ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_routes FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON sales_routes
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE sales_visits ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_visits FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON sales_visits
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE sales_actions ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_actions FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON sales_actions
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
