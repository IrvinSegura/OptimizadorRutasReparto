-- Traffic learned from the GPS: how much longer than the routing engine's time each leg really took. Analytics keeps
-- one observation per visited stop; geo keeps the factors learned from them and whether they apply.

-- One per stop the truck reached: the leg from where it was before (the depot or the previous stop) to it
CREATE TABLE leg_observations (
    stop_id           UUID        PRIMARY KEY,
    organization_id   UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id          UUID        NOT NULL,
    service_date      DATE        NOT NULL,
    -- Left the previous place: the start of the route or the previous stop's proof
    departed_at       TIMESTAMPTZ NOT NULL,
    arrived_at        TIMESTAMPTZ NOT NULL,
    -- What the routing engine says the leg takes, with no traffic
    estimated_seconds INT         NOT NULL,
    actual_seconds    INT         NOT NULL,
    -- What the plan gave the stop, to replay a route's estimates from its start
    service_seconds   INT         NOT NULL,
    CONSTRAINT leg_observations_times_check CHECK (arrived_at > departed_at AND estimated_seconds >= 0)
);

CREATE INDEX leg_observations_day_idx ON leg_observations (organization_id, service_date);
CREATE INDEX leg_observations_route_idx ON leg_observations (route_id);

CREATE TABLE traffic_factors (
    organization_id UUID          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    day_kind        TEXT          NOT NULL,
    -- The hour the band starts; it lasts until the next band's start (0, 7, 9, 13, 16, 20)
    band_start      SMALLINT      NOT NULL,
    factor          NUMERIC(4, 2) NOT NULL,
    -- Legs it was learned from; 0 when it borrows the factor of its whole day
    samples         INT           NOT NULL,
    PRIMARY KEY (organization_id, day_kind, band_start),
    CONSTRAINT traffic_factors_day_kind_check CHECK (day_kind IN ('WEEKDAY', 'SATURDAY', 'SUNDAY')),
    CONSTRAINT traffic_factors_band_check CHECK (band_start IN (0, 7, 9, 13, 16, 20)),
    CONSTRAINT traffic_factors_factor_check CHECK (factor > 0)
);

CREATE TABLE traffic_settings (
    organization_id UUID        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    -- Learned factors only change travel times once someone turns them on
    enabled         BOOLEAN     NOT NULL DEFAULT false,
    learned_at      TIMESTAMPTZ,
    changed_at      TIMESTAMPTZ,
    changed_by      UUID
);

ALTER TABLE leg_observations ENABLE ROW LEVEL SECURITY;
ALTER TABLE leg_observations FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON leg_observations
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE traffic_factors ENABLE ROW LEVEL SECURITY;
ALTER TABLE traffic_factors FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON traffic_factors
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE traffic_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE traffic_settings FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON traffic_settings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
