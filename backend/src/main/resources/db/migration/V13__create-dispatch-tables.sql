-- Execution of published plans: one route per vehicle with its stops, the proof of each delivery, incidents and every
-- action the drivers' phones sent. Routes and stops copy what they need from the plan's snapshot (vehicle, driver,
-- customer, address, windows), so the day reads the same even if the catalogs change. The scenario, vehicle, driver
-- and orders belong to other modules, so they are not foreign keys here.
CREATE TABLE routes (
    id                   UUID                   PRIMARY KEY,
    organization_id      UUID                   NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    scenario_id          UUID                   NOT NULL,
    service_date         DATE                   NOT NULL,
    vehicle_id           UUID                   NOT NULL,
    vehicle_name         TEXT                   NOT NULL,
    plate                TEXT                   NOT NULL,
    driver_id            UUID                   NOT NULL,
    driver_name          TEXT                   NOT NULL,
    depot_id             UUID                   NOT NULL,
    depot_name           TEXT                   NOT NULL,
    depot_point          GEOGRAPHY(Point, 4326) NOT NULL,
    status               TEXT                   NOT NULL,
    planned_start        TIMESTAMPTZ            NOT NULL,
    planned_end          TIMESTAMPTZ            NOT NULL,
    planned_distance_m   BIGINT                 NOT NULL,
    started_at           TIMESTAMPTZ,
    completed_at         TIMESTAMPTZ,
    odometer_start_km    INT,
    odometer_end_km      INT,
    cash_counted_cents   BIGINT,
    cash_closed_at       TIMESTAMPTZ,
    cash_notes           TEXT,
    currency             TEXT                   NOT NULL,
    version              INT                    NOT NULL,
    created_at           TIMESTAMPTZ            NOT NULL,
    updated_at           TIMESTAMPTZ            NOT NULL,
    CONSTRAINT routes_organization_id_key UNIQUE (organization_id, id),
    -- Creating the routes of a plan twice (a redelivered event) adds nothing
    CONSTRAINT routes_scenario_vehicle_key UNIQUE (organization_id, scenario_id, vehicle_id),
    CONSTRAINT routes_status_check CHECK (status IN ('ASSIGNED', 'STARTED', 'COMPLETED')),
    CONSTRAINT routes_odometer_check CHECK (odometer_start_km >= 0 AND odometer_end_km >= odometer_start_km),
    CONSTRAINT routes_cash_check CHECK (cash_counted_cents >= 0),
    CONSTRAINT routes_cash_notes_check CHECK (length(cash_notes) <= 500)
);

CREATE INDEX routes_day_idx ON routes (organization_id, service_date);
CREATE INDEX routes_driver_day_idx ON routes (organization_id, driver_id, service_date);

-- snapshot: customer, address, phone, access notes, windows, quantities and notes as the plan had them
CREATE TABLE stops (
    id               UUID                   PRIMARY KEY,
    organization_id  UUID                   NOT NULL,
    route_id         UUID                   NOT NULL,
    sequence         INT                    NOT NULL,
    location_id      UUID                   NOT NULL,
    customer_name    TEXT                   NOT NULL,
    point            GEOGRAPHY(Point, 4326) NOT NULL,
    snapshot         JSONB                  NOT NULL,
    service_seconds  INT                    NOT NULL,
    amount_due_cents BIGINT                 NOT NULL,
    planned_arrival  TIMESTAMPTZ            NOT NULL,
    planned_departure TIMESTAMPTZ           NOT NULL,
    status           TEXT                   NOT NULL,
    arrived_at       TIMESTAMPTZ,
    completed_at     TIMESTAMPTZ,
    failure_reason   TEXT,
    failure_notes    TEXT,
    cancelled_reason TEXT,
    version          INT                    NOT NULL,
    updated_at       TIMESTAMPTZ            NOT NULL,
    CONSTRAINT stops_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT stops_route_fkey FOREIGN KEY (organization_id, route_id)
        REFERENCES routes (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT stops_status_check CHECK (status IN ('PENDING', 'ARRIVED', 'DELIVERED', 'PARTIALLY_DELIVERED',
        'FAILED', 'SKIPPED', 'CANCELLED')),
    CONSTRAINT stops_failure_check CHECK (status <> 'FAILED' OR failure_reason IS NOT NULL),
    CONSTRAINT stops_notes_check CHECK (length(failure_notes) <= 500 AND length(cancelled_reason) <= 500)
);

CREATE INDEX stops_route_idx ON stops (route_id, sequence);

-- The orders a stop delivers and what happened to each
CREATE TABLE stop_orders (
    organization_id UUID NOT NULL,
    stop_id         UUID NOT NULL,
    order_id        UUID NOT NULL,
    order_ref       TEXT,
    outcome         TEXT,
    reason          TEXT,
    PRIMARY KEY (stop_id, order_id),
    CONSTRAINT stop_orders_stop_fkey FOREIGN KEY (organization_id, stop_id)
        REFERENCES stops (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT stop_orders_outcome_check CHECK (outcome IN ('DELIVERED', 'PARTIALLY_DELIVERED', 'REJECTED')),
    CONSTRAINT stop_orders_reason_check CHECK (length(reason) <= 200)
);

CREATE INDEX stop_orders_order_idx ON stop_orders (organization_id, order_id);

-- Photos and signatures the phones uploaded; actions name them by the id the phone gave them
CREATE TABLE driver_files (
    id              UUID        NOT NULL,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    driver_id       UUID        NOT NULL,
    storage_key     TEXT        NOT NULL,
    content_type    TEXT        NOT NULL,
    size_bytes      INT         NOT NULL,
    uploaded_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, id),
    CONSTRAINT driver_files_type_check CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp'))
);

-- One per completed stop (delivered, partially delivered or failed)
CREATE TABLE proofs_of_delivery (
    stop_id                UUID                   PRIMARY KEY,
    organization_id        UUID                   NOT NULL,
    received_by            TEXT,
    signature_file_id      UUID,
    photo_file_ids         UUID[]                 NOT NULL DEFAULT '{}',
    returned_containers    INT                    NOT NULL DEFAULT 0,
    amount_collected_cents BIGINT                 NOT NULL DEFAULT 0,
    payment_method         TEXT,
    point                  GEOGRAPHY(Point, 4326),
    distance_to_customer_m INT,
    outside_geofence       BOOLEAN                NOT NULL DEFAULT false,
    recorded_at            TIMESTAMPTZ            NOT NULL,
    reviewed_at            TIMESTAMPTZ,
    reviewed_by            UUID,
    CONSTRAINT proofs_of_delivery_stop_fkey FOREIGN KEY (organization_id, stop_id)
        REFERENCES stops (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT proofs_of_delivery_received_by_check CHECK (length(received_by) <= 120),
    CONSTRAINT proofs_of_delivery_payment_check CHECK (
        payment_method IN ('CASH', 'TRANSFER', 'CARD', 'CREDIT') AND amount_collected_cents >= 0),
    CONSTRAINT proofs_of_delivery_containers_check CHECK (returned_containers BETWEEN 0 AND 10000)
);

CREATE TABLE incidents (
    id              UUID                   PRIMARY KEY,
    organization_id UUID                   NOT NULL,
    route_id        UUID                   NOT NULL,
    stop_id         UUID,
    kind            TEXT                   NOT NULL,
    description     TEXT,
    photo_file_ids  UUID[]                 NOT NULL DEFAULT '{}',
    point           GEOGRAPHY(Point, 4326),
    status          TEXT                   NOT NULL,
    reported_at     TIMESTAMPTZ            NOT NULL,
    resolved_by     UUID,
    resolved_at     TIMESTAMPTZ,
    resolution      TEXT,
    CONSTRAINT incidents_route_fkey FOREIGN KEY (organization_id, route_id)
        REFERENCES routes (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT incidents_kind_check CHECK (kind IN ('VEHICLE_BREAKDOWN', 'ACCIDENT', 'TRAFFIC', 'CUSTOMER_CLOSED',
        'OTHER')),
    CONSTRAINT incidents_status_check CHECK (status IN ('OPEN', 'RESOLVED')),
    CONSTRAINT incidents_text_check CHECK (length(description) <= 1000 AND length(resolution) <= 500)
);

CREATE INDEX incidents_route_idx ON incidents (organization_id, route_id);

-- Every action a phone sent, applied at most once: the phone's own UUID is unique per organization, so a batch sent
-- again after losing signal finds its actions already there and answers with their first result
CREATE TABLE driver_actions (
    id               UUID        PRIMARY KEY,
    organization_id  UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    client_action_id UUID        NOT NULL,
    driver_id        UUID        NOT NULL,
    device_id        UUID        NOT NULL,
    route_id         UUID,
    stop_id          UUID,
    kind             TEXT        NOT NULL,
    payload          JSONB       NOT NULL,
    device_time      TIMESTAMPTZ NOT NULL,
    received_at      TIMESTAMPTZ NOT NULL,
    result           TEXT        NOT NULL,
    reason           TEXT,
    CONSTRAINT driver_actions_client_key UNIQUE (organization_id, client_action_id),
    CONSTRAINT driver_actions_result_check CHECK (result IN ('APPLIED', 'REJECTED'))
);

CREATE INDEX driver_actions_route_idx ON driver_actions (organization_id, route_id, device_time);

ALTER TABLE routes ENABLE ROW LEVEL SECURITY;
ALTER TABLE routes FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON routes
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE stops ENABLE ROW LEVEL SECURITY;
ALTER TABLE stops FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON stops
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE stop_orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE stop_orders FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON stop_orders
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE driver_files ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_files FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_files
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE proofs_of_delivery ENABLE ROW LEVEL SECURITY;
ALTER TABLE proofs_of_delivery FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON proofs_of_delivery
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE incidents ENABLE ROW LEVEL SECURITY;
ALTER TABLE incidents FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON incidents
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE driver_actions ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_actions FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_actions
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
