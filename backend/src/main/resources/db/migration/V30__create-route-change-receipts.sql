-- When the office last changed a route on the road (a stop added, moved, cancelled or a note for the driver) and when
-- the driver said they saw it on the phone, so dispatchers know whether a change reached the driver
CREATE TABLE route_change_receipts (
    route_id        UUID        PRIMARY KEY REFERENCES routes (id) ON DELETE CASCADE,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    changed_at      TIMESTAMPTZ NOT NULL,
    seen_at         TIMESTAMPTZ
);

CREATE INDEX route_change_receipts_organization_idx ON route_change_receipts (organization_id);

ALTER TABLE route_change_receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE route_change_receipts FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON route_change_receipts
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
