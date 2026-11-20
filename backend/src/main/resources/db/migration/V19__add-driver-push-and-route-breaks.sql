-- Notices to the driver's phone when the office changes the route, and the breaks a driver takes on it.

-- One Web Push subscription per phone; signing in again on the same phone replaces it. A revoked or deleted phone
-- gets nothing
CREATE TABLE driver_push_subscriptions (
    device_id       UUID        PRIMARY KEY REFERENCES driver_devices (id) ON DELETE CASCADE,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    driver_id       UUID        NOT NULL,
    endpoint        TEXT        NOT NULL,
    p256dh          TEXT        NOT NULL,
    auth            TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT driver_push_subscriptions_endpoint_check CHECK (endpoint LIKE 'https://%' AND length(endpoint) <= 2048),
    CONSTRAINT driver_push_subscriptions_keys_check CHECK (length(p256dh) <= 200 AND length(auth) <= 100)
);

CREATE INDEX driver_push_subscriptions_driver_idx ON driver_push_subscriptions (organization_id, driver_id);

-- A pause on a started route: lunch, refueling, rest. Open while ended_at is null, one at a time
CREATE TABLE route_breaks (
    id              UUID                   PRIMARY KEY,
    organization_id UUID                   NOT NULL,
    route_id        UUID                   NOT NULL,
    started_at      TIMESTAMPTZ            NOT NULL,
    ended_at        TIMESTAMPTZ,
    point           GEOGRAPHY(Point, 4326),
    CONSTRAINT route_breaks_route_fkey FOREIGN KEY (organization_id, route_id)
        REFERENCES routes (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT route_breaks_time_check CHECK (ended_at IS NULL OR ended_at >= started_at)
);

CREATE INDEX route_breaks_route_idx ON route_breaks (route_id, started_at);
CREATE UNIQUE INDEX route_breaks_open_idx ON route_breaks (route_id) WHERE ended_at IS NULL;

ALTER TABLE driver_push_subscriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_push_subscriptions FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_push_subscriptions
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE route_breaks ENABLE ROW LEVEL SECURITY;
ALTER TABLE route_breaks FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON route_breaks
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
