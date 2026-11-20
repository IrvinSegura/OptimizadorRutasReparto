-- The first arrival estimate each stop got once its route was on the street: what the customer was told when the
-- route started (or when the stop was added later). Kept apart from stop_etas, which is replaced on every refresh,
-- so reports can compare it with the real arrival.
CREATE TABLE first_etas (
    stop_id         UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id        UUID        NOT NULL,
    eta             TIMESTAMPTZ NOT NULL,
    computed_at     TIMESTAMPTZ NOT NULL,
    source          TEXT        NOT NULL,
    CONSTRAINT first_etas_source_check CHECK (source IN ('PLAN', 'GPS'))
);

CREATE INDEX first_etas_route_idx ON first_etas (route_id);

ALTER TABLE first_etas ENABLE ROW LEVEL SECURITY;
ALTER TABLE first_etas FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON first_etas
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- Reports keep the estimate after the tracking retention removes it
ALTER TABLE stop_facts ADD COLUMN first_eta TIMESTAMPTZ;
-- Arrival minus the first estimate, late is positive; null until it arrived or without an estimate
ALTER TABLE stop_facts ADD COLUMN eta_error_seconds INT;
