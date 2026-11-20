-- Read model for reports: one row per route and one per stop, rebuilt from dispatch whenever a route changes and
-- every night. They keep what reports need after the source is gone (GPS points expire), and answer a quarter of
-- results with one grouped query. Routes and stops belong to dispatch, so they are not foreign keys here.
CREATE TABLE route_facts (
    route_id          UUID        PRIMARY KEY,
    organization_id   UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    service_date      DATE        NOT NULL,
    vehicle_id        UUID        NOT NULL,
    vehicle_name      TEXT        NOT NULL,
    driver_id         UUID        NOT NULL,
    driver_name       TEXT        NOT NULL,
    status            TEXT        NOT NULL,
    stops_total       INT         NOT NULL,
    planned_meters    BIGINT      NOT NULL,
    -- From the odometer when the driver wrote both readings, else from the GPS path; null when neither is known
    actual_meters     BIGINT,
    actual_source     TEXT,
    planned_seconds   BIGINT      NOT NULL,
    actual_seconds    BIGINT,
    -- Only once the route is finished: fixed cost + km and hours at the organization's rates when it was built
    cost_cents        BIGINT,
    currency          TEXT        NOT NULL,
    -- What the plan loaded over what the vehicle holds, on the fullest dimension; null when the plan lost it
    utilization       NUMERIC(6, 3),
    refreshed_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT route_facts_status_check CHECK (status IN ('ASSIGNED', 'STARTED', 'COMPLETED')),
    CONSTRAINT route_facts_source_check CHECK (actual_source IN ('ODOMETER', 'GPS'))
);

CREATE INDEX route_facts_day_idx ON route_facts (organization_id, service_date);

CREATE TABLE stop_facts (
    stop_id                 UUID                   PRIMARY KEY,
    organization_id         UUID                   NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id                UUID                   NOT NULL REFERENCES route_facts (route_id) ON DELETE CASCADE,
    service_date            DATE                   NOT NULL,
    driver_id               UUID                   NOT NULL,
    location_id             UUID                   NOT NULL,
    customer_code           TEXT,
    customer_name           TEXT                   NOT NULL,
    point                   GEOGRAPHY(Point, 4326) NOT NULL,
    status                  TEXT                   NOT NULL,
    planned_arrival         TIMESTAMPTZ            NOT NULL,
    arrived_at              TIMESTAMPTZ,
    completed_at            TIMESTAMPTZ,
    -- Delivered (fully or partly) before its last window closed plus the tolerance; null unless delivered
    on_time                 BOOLEAN,
    -- Delivered with every order complete; null unless delivered
    in_full                 BOOLEAN,
    failure_reason          TEXT,
    -- Arrival minus the planned arrival, late is positive; null until it arrived
    delay_seconds           INT,
    planned_service_seconds INT                    NOT NULL,
    -- Arrival to the proof; null unless both are known
    actual_service_seconds  INT,
    outside_geofence        BOOLEAN,
    CONSTRAINT stop_facts_status_check CHECK (status IN ('PENDING', 'ARRIVED', 'DELIVERED', 'PARTIALLY_DELIVERED',
        'FAILED', 'SKIPPED'))
);

CREATE INDEX stop_facts_day_idx ON stop_facts (organization_id, service_date);
CREATE INDEX stop_facts_route_idx ON stop_facts (route_id);
CREATE INDEX stop_facts_location_idx ON stop_facts (organization_id, location_id, service_date);

ALTER TABLE route_facts ENABLE ROW LEVEL SECURITY;
ALTER TABLE route_facts FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON route_facts
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE stop_facts ENABLE ROW LEVEL SECURITY;
ALTER TABLE stop_facts FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON stop_facts
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
