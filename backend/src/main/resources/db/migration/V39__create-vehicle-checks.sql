-- The driver's check of the truck before leaving: one per route, with the items that were not right
CREATE TABLE vehicle_checks
(
    id              UUID PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id        UUID        NOT NULL REFERENCES routes (id) ON DELETE CASCADE,
    vehicle_id      UUID        NOT NULL,
    failed_items    TEXT[]      NOT NULL DEFAULT '{}',
    notes           TEXT,
    recorded_at     TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT vehicle_checks_route_key UNIQUE (route_id),
    CONSTRAINT vehicle_checks_items_check CHECK (failed_items <@ ARRAY ['TIRES', 'LIGHTS', 'BRAKES', 'FLUIDS',
        'FUEL', 'DOCUMENTS', 'CARGO_AREA']::TEXT[]),
    CONSTRAINT vehicle_checks_notes_check CHECK (length(notes) <= 500)
);

CREATE INDEX vehicle_checks_vehicle_idx ON vehicle_checks (organization_id, vehicle_id, recorded_at);

ALTER TABLE vehicle_checks ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicle_checks FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON vehicle_checks
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- A truck that leaves with something wrong is an alert for the dispatchers
ALTER TABLE dispatch_alerts DROP CONSTRAINT dispatch_alerts_kind_check;
ALTER TABLE dispatch_alerts ADD CONSTRAINT dispatch_alerts_kind_check CHECK (kind IN ('RUNNING_LATE', 'OFF_ROUTE',
    'OUTSIDE_GEOFENCE', 'STOP_FAILED', 'CUSTOMER_REQUEST', 'VEHICLE_CHECK'));
